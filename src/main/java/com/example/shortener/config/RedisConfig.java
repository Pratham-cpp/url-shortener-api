package com.example.shortener.config;

import java.time.Duration;

import io.lettuce.core.TimeoutOptions;

import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class RedisConfig {

	/** Redis is an optimisation: when a command is slow, give up and use the database instead. */
	private static final Duration COMMAND_TIMEOUT = Duration.ofMillis(500);

	/**
	 * spring.data.redis.timeout covers both connecting and commands. This gives commands their own,
	 * shorter limit, so that a slow first connection is allowed but a slow lookup is not.
	 */
	@Bean
	LettuceClientOptionsBuilderCustomizer shortCommandTimeout() {
		return options -> options.timeoutOptions(TimeoutOptions.enabled(COMMAND_TIMEOUT));
	}
}
