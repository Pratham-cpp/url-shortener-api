package com.example.shortener.ratelimit;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param trustedProxies how many reverse proxies stand in front of this server, see {@link ClientIp}
 */
@ConfigurationProperties("app.rate-limit")
public record RateLimitProperties(int trustedProxies, Policy login, Policy redirect, Policy createLink) {

	public record Policy(int limit, Duration window) {
	}
}
