package dev.shortener.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import dev.shortener.Browser;
import dev.shortener.TestcontainersConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/** The whole service over HTTP with a real PostgreSQL and Redis. Limits have their own test. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "shortener.limits.enabled=false", "management.server.port=0" })
class LinkTests {

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	StringRedisTemplate redis;

	Browser browser;

	@BeforeEach
	void openBrowser() {
		browser = new Browser(port);
	}

	@Test
	void shortLinkRedirectsToTheAddress() {
		HttpResponse<String> created = browser.create("""
				{"url": "https://example.com/a?b=c&d=%20#e"}""");
		assertThat(created.statusCode()).isEqualTo(201);
		String code = JsonPath.read(created.body(), "$.code");
		assertThat(code).matches("[A-Za-z0-9]{7}");
		assertThat(created.headers().firstValue("Location")).hasValue("http://localhost:8080/" + code);

		expectRedirect(code, "https://example.com/a?b=c&d=%20#e");
	}

	@Test
	void redirectIsNotStoredByBrowsers() {
		createAlias("no-store");
		assertThat(browser.get("/no-store").headers().firstValue("Cache-Control")).hasValue("no-store");
	}

	@Test
	void redirectWorksFromTheDatabaseAndThenFromTheCache() {
		createAlias("cached");
		redis.delete("link:cached");
		expectRedirect("cached", "https://example.com/cached");
		assertThat(redis.opsForValue().get("link:cached")).isEqualTo("0 https://example.com/cached");

		jdbc.update("delete from links where code = 'cached'");
		expectRedirect("cached", "https://example.com/cached");
	}

	@Test
	void aliasCanBeTakenOnce() {
		assertThat(createAlias("my-alias").statusCode()).isEqualTo(201);
		assertThat(createAlias("my-alias").statusCode()).isEqualTo(409);
	}

	@Test
	void onlyOneOfManySimultaneousRequestsGetsTheAlias() throws Exception {
		try (var threads = Executors.newFixedThreadPool(20)) {
			Callable<Integer> request = () -> createAlias("popular").statusCode();
			var answers = threads.invokeAll(Stream.generate(() -> request).limit(20).toList());
			assertThat(answers).extracting(answer -> answer.get()).containsOnlyOnce(201).contains(409).hasSize(20);
		}
	}

	@Test
	void aliasWorksRightAfterSomeoneTriedItTooEarly() {
		assertThat(browser.get("/too-early").statusCode()).isEqualTo(404);
		assertThat(redis.hasKey("link:too-early")).isTrue();
		createAlias("too-early");
		expectRedirect("too-early", "https://example.com/too-early");
	}

	@Test
	void expiredLinkIsGoneEvenThoughItIsCached() {
		Instant expiry = Instant.now().plusSeconds(2);
		browser.create("""
				{"url": "https://example.com", "alias": "short-lived", "expiresAt": "%s"}""".formatted(expiry));
		expectRedirect("short-lived", "https://example.com");
		assertThat(redis.hasKey("link:short-lived")).isTrue();

		await().atMost(Duration.ofSeconds(5))
			.untilAsserted(() -> assertThat(browser.get("/short-lived").statusCode()).isEqualTo(410));
		assertThat(Instant.now()).isAfterOrEqualTo(expiry);
	}

	@Test
	void everyClickIsCounted() throws Exception {
		createAlias("clicked");
		try (var threads = Executors.newFixedThreadPool(10)) {
			Callable<Integer> click = () -> browser.get("/clicked").statusCode();
			for (var answer : threads.invokeAll(Stream.generate(() -> click).limit(200).toList())) {
				assertThat(answer.get()).isEqualTo(302);
			}
		}
		await().atMost(Duration.ofSeconds(5))
			.untilAsserted(() -> assertThat((int) JsonPath.read(browser.get("/api/links/clicked").body(), "$.clicks"))
				.isEqualTo(200));
	}

	@Test
	void badRequestsAreRefused() {
		expectBadRequest("""
				{"url": "javascript:alert(1)"}""");
		expectBadRequest("""
				{"url": ""}""");
		expectBadRequest("{}");
		expectBadRequest("not json");
		expectBadRequest("""
				{"url": "https://example.com", "alias": "abc"}""");
		expectBadRequest("""
				{"url": "https://example.com", "alias": "has/slash"}""");
		expectBadRequest("""
				{"url": "https://example.com", "expiresAt": "2020-01-01T00:00:00Z"}""");
	}

	@Test
	void reservedAndUnknownCodes() {
		assertThat(createAlias("error").statusCode()).isEqualTo(409);
		assertThat(browser.get("/unknown").statusCode()).isEqualTo(404);
		assertThat(browser.get("/api/links/unknown").statusCode()).isEqualTo(404);
		assertThat(browser.get("/actuator/health").statusCode()).isEqualTo(404);
	}

	private HttpResponse<String> createAlias(String alias) {
		return browser.create("""
				{"url": "https://example.com/%s", "alias": "%s"}""".formatted(alias, alias));
	}

	private void expectRedirect(String code, String url) {
		HttpResponse<String> answer = browser.get("/" + code);
		assertThat(answer.statusCode()).isEqualTo(302);
		assertThat(answer.headers().firstValue("Location")).hasValue(url);
	}

	private void expectBadRequest(String json) {
		assertThat(browser.create(json).statusCode()).as(json).isEqualTo(400);
	}

}
