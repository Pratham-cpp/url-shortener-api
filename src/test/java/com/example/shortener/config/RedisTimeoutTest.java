package com.example.shortener.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import com.example.shortener.IntegrationTest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;

@IntegrationTest
class RedisTimeoutTest {

	@Autowired
	StringRedisTemplate redis;

	/** Connecting may take long, but a slow command must not hold up a redirect. */
	@Test
	void slowCommandGivesUpQuickly() {
		redis.hasKey("connect-first");
		Instant start = Instant.now();
		// Waits up to 5 seconds for an entry in a list that stays empty.
		assertThatThrownBy(() -> redis.opsForList().leftPop("always-empty", Duration.ofSeconds(5)))
			.isInstanceOf(DataAccessException.class);
		assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(3));
	}
}
