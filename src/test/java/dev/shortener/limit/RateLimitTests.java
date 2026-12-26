package dev.shortener.limit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import dev.shortener.Browser;
import dev.shortener.TestcontainersConfiguration;
import dev.shortener.UrlShortenerApplication;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The limit is 20 at once and then one every 2 seconds, small enough to count exactly. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = { "management.server.port=0",
		"shortener.limits.read.burst=20", "shortener.limits.read.per-second=0.5" })
class RateLimitTests {

	@LocalServerPort
	int port;

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	PostgreSQLContainer postgres;

	@Autowired
	GenericContainer<?> redisContainer;

	@BeforeEach
	void fillAllBuckets() {
		redis.delete(redis.keys("limit:*"));
	}

	@Test
	void twoInstancesShareOneLimit() throws Exception {
		try (var second = new SpringApplicationBuilder(UrlShortenerApplication.class).run("--server.port=0",
				"--management.server.port=0", "--shortener.limits.read.burst=20",
				"--shortener.limits.read.per-second=0.5", "--spring.datasource.url=" + postgres.getJdbcUrl(),
				"--spring.datasource.username=" + postgres.getUsername(),
				"--spring.datasource.password=" + postgres.getPassword(),
				"--spring.data.redis.host=" + redisContainer.getHost(),
				"--spring.data.redis.port=" + redisContainer.getMappedPort(6379))) {
			int secondPort = second.getEnvironment().getRequiredProperty("local.server.port", int.class);
			var browsers = List.of(new Browser(port), new Browser(secondPort));

			List<Callable<Integer>> requests = new ArrayList<>();
			for (int i = 0; i < 200; i++) {
				Browser browser = browsers.get(i % 2);
				requests.add(() -> browser.get("/no-such-link").statusCode());
			}
			long start = System.nanoTime();
			int allowed = 0;
			try (var threads = Executors.newFixedThreadPool(40)) {
				for (var answer : threads.invokeAll(requests)) {
					assertThat(answer.get()).isIn(404, 429);
					allowed += answer.get() == 404 ? 1 : 0;
				}
			}
			long refilled = (System.nanoTime() - start) / 2_000_000_000L + 1;
			assertThat(allowed).isBetween(20, 20 + (int) refilled);
		}
	}

	@Test
	void waitingAsLongAsToldIsEnough() throws Exception {
		var browser = new Browser(port);
		HttpResponse<String> answer = browser.get("/no-such-link");
		for (int i = 0; i < 30 && answer.statusCode() != 429; i++) {
			answer = browser.get("/no-such-link");
		}
		assertThat(answer.statusCode()).isEqualTo(429);
		assertThat(answer.headers().firstValue("Content-Type")).hasValue("application/problem+json");
		long seconds = Long.parseLong(answer.headers().firstValue("Retry-After").orElseThrow());
		assertThat(seconds).isBetween(1L, 2L);

		Thread.sleep(seconds * 1000);
		assertThat(browser.get("/no-such-link").statusCode()).isEqualTo(404);
	}

	@Test
	void creatingAndReadingHaveSeparateLimits() {
		var browser = new Browser(port);
		for (int i = 0; i < 21; i++) {
			browser.get("/no-such-link");
		}
		assertThat(browser.get("/no-such-link").statusCode()).isEqualTo(429);
		assertThat(browser.create("""
				{"url": "https://example.com"}""").statusCode()).isEqualTo(201);
	}

}
