package dev.shortener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.GenericContainer;

/** Links keep working without Redis. Only the limits are lost, until it is back. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = { "management.server.port=0",
		"shortener.limits.read.burst=5", "shortener.limits.read.per-second=0.01" })
@DirtiesContext
class RedisDownTests {

	@LocalServerPort
	int port;

	@Autowired
	GenericContainer<?> redisContainer;

	@Test
	void linksWorkWhileRedisIsStuckAndWhileItIsGone() {
		var browser = new Browser(port);
		assertThat(browser.create("""
				{"url": "https://example.com", "alias": "steady"}""").statusCode()).isEqualTo(201);
		for (int i = 0; i < 5; i++) {
			assertThat(browser.get("/steady").statusCode()).isEqualTo(302);
		}
		assertThat(browser.get("/steady").statusCode()).as("limit while Redis works").isEqualTo(429);

		var docker = redisContainer.getDockerClient();
		// Paused is the harder case: connections stay open but nothing ever answers.
		docker.pauseContainerCmd(redisContainer.getContainerId()).exec();
		long start = System.nanoTime();
		for (int i = 0; i < 100; i++) {
			assertThat(browser.get("/steady").statusCode()).isEqualTo(302);
		}
		Duration taken = Duration.ofNanos(System.nanoTime() - start);
		assertThat(taken).as("100 redirects without waiting for Redis each time").isLessThan(Duration.ofSeconds(5));

		docker.unpauseContainerCmd(redisContainer.getContainerId()).exec();
		await().atMost(Duration.ofSeconds(10))
			.untilAsserted(() -> assertThat(browser.get("/steady").statusCode()).as("limit is back").isEqualTo(429));

		redisContainer.stop();
		await().atMost(Duration.ofSeconds(5))
			.untilAsserted(() -> assertThat(browser.get("/steady").statusCode()).isEqualTo(302));
		assertThat(browser.create("""
				{"url": "https://example.com", "alias": "created-without-redis"}""").statusCode()).isEqualTo(201);
		assertThat(browser.get("/created-without-redis").statusCode()).isEqualTo(302);
	}

}
