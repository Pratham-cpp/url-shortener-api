package com.example.shortener;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Signs up a fresh user per test, so tests never depend on each other's data. */
public final class TestUsers {

	public static final String PASSWORD = "correct horse battery";

	private TestUsers() {
	}

	public static String uniqueEmail() {
		return UUID.randomUUID() + "@example.com";
	}

	/** Returns an Authorization header value. */
	public static String signup(MockMvc mvc) throws Exception {
		return signup(mvc, uniqueEmail());
	}

	public static String signup(MockMvc mvc, String email) throws Exception {
		String body = mvc.perform(post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
				.content(credentials(email, PASSWORD))).andReturn().getResponse().getContentAsString();
		return "Bearer " + JsonPath.read(body, "$.accessToken");
	}

	public static String credentials(String email, String password) {
		return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
	}
}
