package dev.shortener.redis;

import java.util.Optional;
import java.util.function.Supplier;

import jakarta.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnectionCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every Redis call goes through here, because the service must keep working without Redis.
 * After a failure, requests skip Redis until a check in the background has reached it again.
 * Requests must not do that check themselves: opening a connection includes looking up the
 * host name, which can take seconds when the host is gone and ignores the Redis timeout.
 */
@Component
public class RedisGuard {

	private static final Logger log = LoggerFactory.getLogger(RedisGuard.class);

	private final StringRedisTemplate redis;

	private volatile boolean working;

	RedisGuard(StringRedisTemplate redis) {
		this.redis = redis;
	}

	/** Empty when Redis did not answer, or when it had nothing to return. */
	public <T> Optional<T> call(Supplier<T> command) {
		if (!working) {
			return Optional.empty();
		}
		try {
			return Optional.ofNullable(command.get());
		}
		catch (DataAccessException ex) {
			working = false;
			log.warn("Redis is not answering. Limits are off and redirects use the database: {}", ex.getMessage());
			return Optional.empty();
		}
	}

	/** Also runs once before the first request, so the limits apply from the start. */
	@PostConstruct
	@Scheduled(fixedDelay = 1000)
	void check() {
		if (working) {
			return;
		}
		try {
			redis.execute((RedisCallback<String>) RedisConnectionCommands::ping);
			working = true;
			log.info("Redis is answering");
		}
		catch (DataAccessException ex) {
			log.debug("Redis is still not answering", ex);
		}
	}

}
