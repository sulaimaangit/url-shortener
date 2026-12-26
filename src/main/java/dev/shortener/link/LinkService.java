package dev.shortener.link;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import dev.shortener.link.Link.Target;
import dev.shortener.link.LinkCache.Answer;
import dev.shortener.link.UrlRules.InvalidLinkException;

import org.springframework.stereotype.Service;

@Service
class LinkService {

	private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

	/** 62^7 is about 3.5 trillion codes, so guessing one or drawing one twice is unlikely. */
	private static final int CODE_LENGTH = 7;

	/** Addresses the web server uses itself. */
	private static final Set<String> RESERVED = Set.of("error");

	private final SecureRandom random = new SecureRandom();

	private final LinkRepository links;

	private final LinkCache cache;

	private final UrlRules rules;

	LinkService(LinkRepository links, LinkCache cache, UrlRules rules) {
		this.links = links;
		this.cache = cache;
		this.rules = rules;
	}

	/** @param alias the wanted code, or null for a random one */
	Link create(String url, String alias, Instant expiresAt) {
		rules.check(url);
		if (expiresAt != null && !expiresAt.isAfter(Instant.now())) {
			throw new InvalidLinkException("expiresAt must be in the future");
		}
		Link link = alias == null ? withRandomCode(url, expiresAt) : withAlias(alias, url, expiresAt);
		cache.put(link.code(), link.target());
		return link;
	}

	Optional<Target> resolve(String code) {
		Optional<Answer> cached = cache.get(code);
		if (cached.isPresent()) {
			return cached.get().target();
		}
		Optional<Target> target = links.find(code).map(Link::target);
		cache.putIfAbsent(code, target);
		return target;
	}

	private Link withAlias(String alias, String url, Instant expiresAt) {
		if (RESERVED.contains(alias)) {
			throw new AliasTakenException(alias);
		}
		return links.insert(alias, url, expiresAt).orElseThrow(() -> new AliasTakenException(alias));
	}

	private Link withRandomCode(String url, Instant expiresAt) {
		for (int attempt = 0; attempt < 5; attempt++) {
			Optional<Link> link = links.insert(randomCode(), url, expiresAt);
			if (link.isPresent()) {
				return link.get();
			}
		}
		throw new IllegalStateException("Five random codes in a row were taken");
	}

	private String randomCode() {
		var code = new StringBuilder(CODE_LENGTH);
		for (int i = 0; i < CODE_LENGTH; i++) {
			code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
		}
		return code.toString();
	}

	static class AliasTakenException extends RuntimeException {

		AliasTakenException(String alias) {
			super("The alias '" + alias + "' is already taken");
		}

	}

}
