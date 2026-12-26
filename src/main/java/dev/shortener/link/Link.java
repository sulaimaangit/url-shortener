package dev.shortener.link;

import java.time.Instant;

/** @param expiresAt null for a link that never expires */
record Link(String code, String url, Instant createdAt, Instant expiresAt, long clicks) {

	Target target() {
		return new Target(url, expiresAt);
	}

	/** The part of a link a redirect needs. It never changes, so a cached copy cannot be stale. */
	record Target(String url, Instant expiresAt) {

		boolean isExpired() {
			return expiresAt != null && !Instant.now().isBefore(expiresAt);
		}

	}

}
