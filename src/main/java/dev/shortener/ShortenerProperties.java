package dev.shortener;

import java.net.URI;
import java.time.Duration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param baseUrl the public address that short links start with */
@Validated
@ConfigurationProperties("shortener")
public record ShortenerProperties(@NotNull URI baseUrl, @Valid @NotNull Cache cache, @Valid @NotNull Limits limits) {

	/** @param missTtl how long to remember that a code does not exist */
	public record Cache(boolean enabled, @NotNull Duration ttl, @NotNull Duration missTtl) {
	}

	public record Limits(boolean enabled, @Valid @NotNull Limit create, @Valid @NotNull Limit read) {
	}

	/** @param burst how many requests a quiet client can send at once */
	public record Limit(@Min(1) int burst, @DecimalMin("0.001") double perSecond) {
	}

}
