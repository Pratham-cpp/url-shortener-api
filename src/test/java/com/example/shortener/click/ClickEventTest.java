package com.example.shortener.click;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class ClickEventTest {

	private static ClickEvent click(String country, String referrer, String userAgent) {
		return ClickEvent.of(1, Instant.EPOCH, country, referrer, userAgent);
	}

	@Test
	void keepsOnlyTheReferrerHost() {
		assertThat(click(null, "https://News.Example.com/search?q=secret", null).referrer()).isEqualTo("news.example.com");
		assertThat(click(null, "not a url", null).referrer()).isNull();
		assertThat(click(null, "", null).referrer()).isNull();
		assertThat(click(null, null, null).referrer()).isNull();
	}

	@Test
	void acceptsOnlyRealCountryCodes() {
		assertThat(click("IN", null, null).country()).isEqualTo("IN");
		assertThat(click("XX", null, null).country()).isNull();
		assertThat(click("'; DROP", null, null).country()).isNull();
	}

	@Test
	void cutsLongUserAgents() {
		assertThat(click(null, null, "x".repeat(5000)).userAgent()).hasSize(512);
	}
}
