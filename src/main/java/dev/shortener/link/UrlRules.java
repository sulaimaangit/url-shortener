package dev.shortener.link;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Set;

import dev.shortener.ShortenerProperties;

import org.springframework.stereotype.Component;

/** Decides which addresses may be shortened. */
@Component
class UrlRules {

	/** A list of what is allowed. A list of what is not would miss the next dangerous scheme. */
	private static final Set<String> SCHEMES = Set.of("http", "https");

	private static final int LONGEST = 2048;

	private final String ownHost;

	UrlRules(ShortenerProperties properties) {
		this.ownHost = properties.baseUrl().getHost();
	}

	void check(String url) {
		if (url.length() > LONGEST) {
			throw new InvalidLinkException("The url is longer than " + LONGEST + " characters");
		}
		URI uri = parse(url);
		if (uri.getScheme() == null || !SCHEMES.contains(uri.getScheme().toLowerCase())) {
			throw new InvalidLinkException("The url must start with http:// or https://");
		}
		if (uri.getHost() == null) {
			throw new InvalidLinkException("The url has no valid host name");
		}
		if (uri.getUserInfo() != null) {
			// https://bank.example@evil.example opens evil.example
			throw new InvalidLinkException("The url must not contain a user name or password");
		}
		if (uri.getHost().equalsIgnoreCase(ownHost)) {
			throw new InvalidLinkException("The url must not point back to this service");
		}
	}

	private static URI parse(String url) {
		try {
			return new URI(url);
		}
		catch (URISyntaxException ex) {
			throw new InvalidLinkException("The url is not valid: " + ex.getReason());
		}
	}

	static class InvalidLinkException extends RuntimeException {

		InvalidLinkException(String message) {
			super(message);
		}

	}

}
