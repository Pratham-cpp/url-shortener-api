package com.example.shortener.ratelimit;

import java.time.Duration;

/**
 * What this application needs from a rate limiter. The real algorithm lives in the separate
 * rate-limiter repository; a small adapter bean connects it here.
 */
public interface RateLimiter {

	/** Counts one request against {@code key}. Must be atomic across threads and servers. */
	Decision tryAcquire(String key, int limit, Duration window);

	/** {@code retryAfter} is how long to wait before trying again, zero when allowed. */
	record Decision(boolean allowed, Duration retryAfter) {

		public static final Decision ALLOWED = new Decision(true, Duration.ZERO);
	}
}
