package dev.shortener.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisGuardTests {

	private final StringRedisTemplate redis = mock();

	private final RedisGuard guard = new RedisGuard(redis);

	/** Found in Compose: each redirect waited 5 s for the DNS lookup of the stopped container. */
	@Test
	void afterAFailureRequestsDoNotTouchRedisUntilTheBackgroundCheckReachedIt() {
		var calls = new AtomicInteger();
		guard.check();
		assertThat(guard.call(() -> "answer")).hasValue("answer");

		assertThat(guard.call(() -> {
			calls.incrementAndGet();
			throw new RedisConnectionFailureException("gone");
		})).isEmpty();
		assertThat(guard.call(calls::incrementAndGet)).isEmpty();
		assertThat(calls).hasValue(1);

		given(redis.execute(any(RedisCallback.class))).willThrow(new RedisConnectionFailureException("still gone"))
			.willReturn("PONG");
		guard.check();
		assertThat(guard.call(calls::incrementAndGet)).isEmpty();
		assertThat(calls).hasValue(1);

		guard.check();
		assertThat(guard.call(() -> "answer")).hasValue("answer");
	}

}
