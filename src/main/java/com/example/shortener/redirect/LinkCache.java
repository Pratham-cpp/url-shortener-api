package com.example.shortener.redirect;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Short code to link, in Redis. Only working links are cached. Every method survives Redis being
 * down: the cache makes redirects faster, but redirects must not depend on it.
 */
@Component
public class LinkCache {

	private static final Logger log = LoggerFactory.getLogger(LinkCache.class);

	private final StringRedisTemplate redis;
	private final JsonMapper json;
	private final Clock clock;
	private final Duration ttl;

	LinkCache(StringRedisTemplate redis, JsonMapper json, Clock clock, @Value("${app.link-cache-ttl}") Duration ttl) {
		this.redis = redis;
		this.json = json;
		this.clock = clock;
		this.ttl = ttl;
	}

	public Optional<CachedLink> get(String shortCode) {
		try {
			String value = redis.opsForValue().get(key(shortCode));
			return value == null ? Optional.empty() : Optional.of(json.readValue(value, CachedLink.class));
		}
		catch (DataAccessException | JacksonException e) {
			log.warn("Link cache read failed, using the database: {}", e.toString());
			return Optional.empty();
		}
	}

	public void put(String shortCode, CachedLink link) {
		Duration lifetime = ttl;
		if (link.expiresAt() != null) {
			// Redis drops the entry at the moment the link expires, so expiry needs no eviction job.
			Duration untilExpiry = Duration.between(clock.instant(), link.expiresAt());
			lifetime = untilExpiry.compareTo(ttl) < 0 ? untilExpiry : ttl;
		}
		if (lifetime.toMillis() <= 0) {
			return;
		}
		try {
			redis.opsForValue().set(key(shortCode), json.writeValueAsString(link), lifetime);
		}
		catch (DataAccessException e) {
			log.warn("Link cache write failed: {}", e.toString());
		}
	}

	public void evict(String shortCode) {
		try {
			redis.delete(key(shortCode));
		}
		catch (DataAccessException e) {
			// The entry then lives until its TTL ends. That bound is why every entry has one.
			log.error("Link cache eviction failed for {}: {}", shortCode, e.toString());
		}
	}

	private static String key(String shortCode) {
		return "link:" + shortCode;
	}
}
