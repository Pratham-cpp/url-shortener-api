package com.example.shortener.ratelimit;

import java.time.Duration;

import com.example.shortener.common.ApiException;

import org.springframework.http.HttpStatus;

public class RateLimitExceededException extends ApiException {

	private final long retryAfterSeconds;

	RateLimitExceededException(Duration retryAfter) {
		super(HttpStatus.TOO_MANY_REQUESTS, "rate_limited", "Too many requests, please try again later");
		// Round up: telling a client "0 seconds" would invite an immediate retry that fails again.
		this.retryAfterSeconds = Math.max(1, (long) Math.ceil(retryAfter.toMillis() / 1000.0));
	}

	public long getRetryAfterSeconds() {
		return retryAfterSeconds;
	}
}
