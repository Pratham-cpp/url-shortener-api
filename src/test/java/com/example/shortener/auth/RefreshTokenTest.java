package com.example.shortener.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.shortener.IntegrationTest;
import com.example.shortener.TestUsers;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class RefreshTokenTest {

	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcTemplate jdbc;

	String email;
	Cookie first;

	@BeforeEach
	void signup() throws Exception {
		email = TestUsers.uniqueEmail();
		first = mvc.perform(post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
			.content(TestUsers.credentials(email, TestUsers.PASSWORD))).andReturn().getResponse().getCookie("refresh_token");
	}

	private ResultActions refresh(Cookie cookie) throws Exception {
		return mvc.perform(post("/api/v1/auth/refresh").cookie(cookie));
	}

	private Cookie refreshOk(Cookie cookie) throws Exception {
		return refresh(cookie).andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isNotEmpty())
			.andReturn().getResponse().getCookie("refresh_token");
	}

	private void pretendUsedAMinuteAgo() {
		jdbc.update("UPDATE refresh_tokens SET used_at = used_at - interval '1 minute' WHERE user_id = (SELECT id FROM users WHERE email = ?)", email);
	}

	@Test
	void cookieIsProtectedAndOnlyItsHashIsStored() {
		assertThat(first.isHttpOnly()).isTrue();
		assertThat(first.getSecure()).isTrue();
		assertThat(first.getPath()).isEqualTo("/api/v1/auth");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE token_hash = ?", Integer.class, first.getValue())).isZero();
	}

	@Test
	void eachTokenWorksOnceAndGivesANewOne() throws Exception {
		Cookie second = refreshOk(first);
		assertThat(second.getValue()).isNotEqualTo(first.getValue());
		refresh(first).andExpect(status().isUnauthorized());
		refreshOk(second); // an almost simultaneous second use is not treated as theft
	}

	@Test
	void reusingAnOldTokenEndsTheWholeLogin() throws Exception {
		Cookie second = refreshOk(first);
		pretendUsedAMinuteAgo();
		refresh(first).andExpect(status().isUnauthorized());
		refresh(second).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("invalid_refresh_token"));
	}

	@Test
	void expiredUnknownAndMissingTokensAreRefused() throws Exception {
		jdbc.update("UPDATE refresh_tokens SET expires_at = now() - interval '1 second' WHERE user_id = (SELECT id FROM users WHERE email = ?)", email);
		refresh(first).andExpect(status().isUnauthorized());
		refresh(new Cookie("refresh_token", "made-up")).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/v1/auth/refresh")).andExpect(status().isUnauthorized());
	}

	@Test
	void logoutEndsTheLoginAndClearsTheCookie() throws Exception {
		Cookie cleared = mvc.perform(post("/api/v1/auth/logout").cookie(first)).andExpect(status().isNoContent())
			.andReturn().getResponse().getCookie("refresh_token");
		assertThat(cleared.getMaxAge()).isZero();
		refresh(first).andExpect(status().isUnauthorized());
	}

	@Test
	void otherWebsitesCannotUseTheCookie() throws Exception {
		mvc.perform(post("/api/v1/auth/refresh").cookie(first).header("Origin", "http://evil.test")).andExpect(status().isForbidden());
		refreshOk(first);
	}
}
