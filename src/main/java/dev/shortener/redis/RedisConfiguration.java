package dev.shortener.redis;

import java.time.Duration;

import io.lettuce.core.ClientOptions.DisconnectedBehavior;
import io.lettuce.core.resource.Delay;

import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class RedisConfiguration {

	/** By default commands queue up while disconnected and fail only after the timeout. */
	@Bean
	LettuceClientOptionsBuilderCustomizer failFastWhenDisconnected() {
		return options -> options.disconnectedBehavior(DisconnectedBehavior.REJECT_COMMANDS);
	}

	/** The default wait between attempts grows to 30 s, so limits would stay off that long. */
	@Bean
	ClientResourcesBuilderCustomizer reconnectEverySecond() {
		return resources -> resources.reconnectDelay(Delay.constant(Duration.ofSeconds(1)));
	}

}
