package dev.shortener.link;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;

import dev.shortener.ShortenerProperties;
import dev.shortener.link.UrlRules.InvalidLinkException;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UrlRulesTests {

	private final UrlRules rules = new UrlRules(new ShortenerProperties(URI.create("https://sho.rt"), null, null));

	@ParameterizedTest
	@ValueSource(strings = { "https://example.com", "HTTP://EXAMPLE.COM/a?b=c#d", "https://example.com:8443/%20",
			"http://192.0.2.1/", "https://xn--bcher-kva.example/", "https://example.com/?next=javascript:alert(1)" })
	void acceptsWebAddresses(String url) {
		assertThatCode(() -> rules.check(url)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@ValueSource(strings = { "javascript:alert(1)", "JaVaScRiPt:alert(1)", " javascript:alert(1)",
			"java\nscript:alert(1)", "data:text/html,<script>alert(1)</script>", "data:text/html;base64,PHNjcmlwdD4=",
			"file:///etc/passwd", "ftp://example.com/file", "vbscript:msgbox(1)", "intent://scan/#Intent;end",
			"//example.com", "/relative", "example.com", "", "https://", "https:///path", "http:example.com",
			"https://bank.example@evil.example/", "https://user:secret@example.com/", "https://example.com/a b",
			"https://example.com/\r\nSet-Cookie: a=b", "https://sho.rt/abcd", "https://SHO.RT/abcd" })
	void refusesEverythingElse(String url) {
		assertThatThrownBy(() -> rules.check(url)).isInstanceOf(InvalidLinkException.class);
	}

	@ParameterizedTest
	@ValueSource(ints = { 2049, 100_000 })
	void refusesVeryLongAddresses(int length) {
		String url = "https://example.com/" + "a".repeat(length - "https://example.com/".length());
		assertThatThrownBy(() -> rules.check(url)).isInstanceOf(InvalidLinkException.class);
		assertThatCode(() -> rules.check(url.substring(0, 2048))).doesNotThrowAnyException();
	}

}
