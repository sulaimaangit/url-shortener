package dev.shortener.link;

import java.time.Instant;
import java.util.Optional;

import dev.shortener.ShortenerProperties;
import dev.shortener.link.Link.Target;
import dev.shortener.redis.RedisGuard;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Remembers in Redis where codes lead, and which codes lead nowhere. */
@Component
class LinkCache {

	private static final String MISSING = "-";

	private final StringRedisTemplate redis;

	private final RedisGuard guard;

	private final ShortenerProperties.Cache settings;

	LinkCache(StringRedisTemplate redis, RedisGuard guard, ShortenerProperties properties) {
		this.redis = redis;
		this.guard = guard;
		this.settings = properties.cache();
	}

	/** Empty when the cache cannot say. An answer without a target means there is no such link. */
	Optional<Answer> get(String code) {
		if (!settings.enabled()) {
			return Optional.empty();
		}
		return guard.call(() -> redis.opsForValue().get(key(code))).map(LinkCache::decode);
	}

	/** For a new link. Replaces an earlier note that the code does not exist. */
	void put(String code, Target target) {
		if (settings.enabled()) {
			guard.call(() -> {
				redis.opsForValue().set(key(code), encode(target), settings.ttl());
				return null;
			});
		}
	}

	/**
	 * For the result of a database lookup. Never replaces what is there: the link may have
	 * been created after this lookup missed it.
	 */
	void putIfAbsent(String code, Optional<Target> target) {
		if (settings.enabled()) {
			guard.call(() -> redis.opsForValue()
				.setIfAbsent(key(code), target.map(LinkCache::encode).orElse(MISSING),
						target.isPresent() ? settings.ttl() : settings.missTtl()));
		}
	}

	private static String key(String code) {
		return "link:" + code;
	}

	/** The expiry in milliseconds, or 0 for never, then a space and the address. */
	private static String encode(Target target) {
		return (target.expiresAt() == null ? 0 : target.expiresAt().toEpochMilli()) + " " + target.url();
	}

	private static Answer decode(String value) {
		if (value.equals(MISSING)) {
			return new Answer(Optional.empty());
		}
		int space = value.indexOf(' ');
		long expiry = Long.parseLong(value.substring(0, space));
		return new Answer(
				Optional.of(new Target(value.substring(space + 1), expiry == 0 ? null : Instant.ofEpochMilli(expiry))));
	}

	record Answer(Optional<Target> target) {
	}

}
