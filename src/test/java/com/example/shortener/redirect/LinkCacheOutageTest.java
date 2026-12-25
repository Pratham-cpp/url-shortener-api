package com.example.shortener.redirect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import tools.jackson.databind.json.JsonMapper;

class LinkCacheOutageTest {

	@Test
	void everyOperationSurvivesRedisBeingDown() {
		StringRedisTemplate redis = mock(StringRedisTemplate.class);
		when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("down"));
		when(redis.delete(anyString())).thenThrow(new RedisConnectionFailureException("down"));
		LinkCache cache = new LinkCache(redis, JsonMapper.builder().build(), Clock.systemUTC(), Duration.ofMinutes(1));

		assertThat(cache.get("abc")).isEmpty();
		assertThatCode(() -> cache.put("abc", new CachedLink(1, "https://example.com", null))).doesNotThrowAnyException();
		assertThatCode(() -> cache.evict("abc")).doesNotThrowAnyException();
	}
}
