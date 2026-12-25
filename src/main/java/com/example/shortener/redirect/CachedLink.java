package com.example.shortener.redirect;

import java.time.Instant;

import com.example.shortener.link.Link;

/** The few fields a redirect needs, small enough to keep in Redis. */
public record CachedLink(long linkId, String url, Instant expiresAt) {

	static CachedLink of(Link link) {
		return new CachedLink(link.getId(), link.getOriginalUrl(), link.getExpiresAt());
	}

	boolean isExpired(Instant now) {
		return expiresAt != null && !expiresAt.isAfter(now);
	}
}
