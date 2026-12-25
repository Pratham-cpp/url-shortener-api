package com.example.shortener.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class RateLimitConfig implements WebMvcConfigurer {

	private static final Logger log = LoggerFactory.getLogger(RateLimitConfig.class);

	private final RateLimitInterceptor interceptor;

	RateLimitConfig(RateLimitInterceptor interceptor) {
		this.interceptor = interceptor;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(interceptor).excludePathPatterns("/error");
	}

	@Configuration
	static class LimiterConfig {

		// TODO(part 5): replace this bean with an adapter around the rate-limiter library once its
		// RedisRateLimiter is written. The library's README shows the few lines needed.
		@Bean
		RateLimiter rateLimiter() {
			log.warn("NO RATE LIMITING: the rate-limiter library is not connected yet");
			return (key, limit, window) -> RateLimiter.Decision.ALLOWED;
		}
	}
}
