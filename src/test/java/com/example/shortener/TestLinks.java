package com.example.shortener;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Creates links through the API. */
public final class TestLinks {

	public record Created(int id, String shortCode) {
	}

	private TestLinks() {
	}

	public static Created create(MockMvc mvc, String bearer) throws Exception {
		DocumentContext body = JsonPath.parse(mvc.perform(post("/api/v1/links").header("Authorization", bearer)
			.contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"https://example.com\"}"))
			.andReturn().getResponse().getContentAsString());
		return new Created(body.read("$.id"), body.read("$.shortCode"));
	}
}
