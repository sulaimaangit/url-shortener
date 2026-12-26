package dev.shortener.limit;

import java.time.Duration;
import java.util.List;

import dev.shortener.ShortenerProperties.Limit;
import dev.shortener.redis.RedisGuard;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** Token bucket kept in Redis, so all instances share one count per client. */
@Component
class RateLimiter {

	@SuppressWarnings("rawtypes")
	private static final RedisScript<List> TAKE_TOKEN = RedisScript.of(new ClassPathResource("token-bucket.lua"),
			List.class);

	private final StringRedisTemplate redis;

	private final RedisGuard guard;

	RateLimiter(StringRedisTemplate redis, RedisGuard guard) {
		this.redis = redis;
		this.guard = guard;
	}

	/** Allows the request when Redis is down: losing the limit is better than losing the links. */
	Decision take(String client, Limit limit) {
		return guard
			.call(() -> redis.execute(TAKE_TOKEN, List.of("limit:" + client), String.valueOf(limit.burst()),
					String.valueOf(limit.perSecond())))
			.map(answer -> new Decision((long) answer.get(0) == 1, Duration.ofMillis((long) answer.get(1))))
			.orElse(Decision.ALLOWED);
	}

	record Decision(boolean allowed, Duration retryAfter) {

		static final Decision ALLOWED = new Decision(true, Duration.ZERO);

	}

}
