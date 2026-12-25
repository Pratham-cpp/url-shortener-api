package com.example.shortener.redirect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;

import com.example.shortener.IntegrationTest;
import com.example.shortener.TestUsers;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class RedirectTest {

	@Autowired
	MockMvc mvc;
	@Autowired
	StringRedisTemplate redis;
	@Autowired
	JdbcTemplate jdbc;

	String bearer;

	@BeforeEach
	void signup() throws Exception {
		bearer = TestUsers.signup(mvc);
	}

	private DocumentContext createLink(Instant expiresAt) throws Exception {
		String expiry = expiresAt == null ? "null" : "\"" + expiresAt + "\"";
		return JsonPath.parse(mvc.perform(post("/api/v1/links").header("Authorization", bearer)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"url\":\"https://example.com/a?b=c\",\"expiresAt\":" + expiry + "}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
	}

	@Test
	void redirectsWithoutLoginAndFillsTheCache() throws Exception {
		String code = createLink(null).read("$.shortCode");
		assertThat(redis.hasKey("link:" + code)).isFalse();
		mvc.perform(get("/" + code)).andExpect(status().isFound())
			.andExpect(header().string("Location", "https://example.com/a?b=c"))
			.andExpect(header().string("Cache-Control", "no-store"));
		assertThat(redis.getExpire("link:" + code)).isBetween(1L, 600L);
	}

	@Test
	void secondRequestIsServedFromTheCache() throws Exception {
		String code = createLink(null).read("$.shortCode");
		mvc.perform(get("/" + code)).andExpect(status().isFound());
		// Change the row behind the application's back: a cached answer does not notice.
		jdbc.update("UPDATE links SET original_url = 'https://changed.example' WHERE short_code = ?", code);
		mvc.perform(get("/" + code)).andExpect(header().string("Location", "https://example.com/a?b=c"));
	}

	@Test
	void deactivatingEvictsTheCacheAndGives410() throws Exception {
		DocumentContext link = createLink(null);
		String code = link.read("$.shortCode");
		mvc.perform(get("/" + code)).andExpect(status().isFound());
		mvc.perform(delete("/api/v1/links/" + link.read("$.id")).header("Authorization", bearer))
			.andExpect(status().isNoContent());
		assertThat(redis.hasKey("link:" + code)).isFalse();
		mvc.perform(get("/" + code)).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("link_gone"));
	}

	@Test
	void cacheEntryDoesNotOutliveTheLink() throws Exception {
		String code = createLink(Instant.now().plus(Duration.ofSeconds(2))).read("$.shortCode");
		mvc.perform(get("/" + code)).andExpect(status().isFound());
		assertThat(redis.getExpire("link:" + code)).isLessThanOrEqualTo(2);
		Thread.sleep(2100);
		mvc.perform(get("/" + code)).andExpect(status().isGone());
		assertThat(redis.hasKey("link:" + code)).isFalse();
	}

	@Test
	void unknownCodeGives404() throws Exception {
		mvc.perform(get("/no-such-code")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("link_not_found"));
	}

	@Test
	void corruptCacheEntryFallsBackToTheDatabase() throws Exception {
		String code = createLink(null).read("$.shortCode");
		redis.opsForValue().set("link:" + code, "not json");
		mvc.perform(get("/" + code)).andExpect(status().isFound());
	}
}
