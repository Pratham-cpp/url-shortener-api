package com.example.shortener.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.shortener.IntegrationTest;
import com.example.shortener.TestUsers;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@IntegrationTest
class ErrorFormatTest {

	@Autowired
	MockMvc mvc;

	private void check(MockHttpServletRequestBuilder request, int status, String code) throws Exception {
		mvc.perform(request).andExpect(status().is(status))
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.status").value(status))
			.andExpect(jsonPath("$.code").value(code))
			.andExpect(jsonPath("$.detail").isNotEmpty())
			.andExpect(jsonPath("$.requestId").isNotEmpty())
			.andExpect(header().exists("X-Request-Id"));
	}

	@Test
	void everyKindOfErrorHasTheSameShape() throws Exception {
		String bearer = TestUsers.signup(mvc);
		check(get("/no-such-link"), 404, "link_not_found");                                             // our own
		check(get("/api/v1/links"), 401, "unauthorized");                                               // Spring Security
		check(get("/api/v1/nothing").header("Authorization", bearer), 404, "not_found");                // unknown path
		check(put("/api/v1/links").header("Authorization", bearer), 405, "method_not_allowed");
		check(get("/api/v1/links?page=abc").header("Authorization", bearer), 400, "invalid_request");   // wrong type
		check(get("/api/v1/links?size=0").header("Authorization", bearer), 400, "invalid_request");     // out of range
		check(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{"), 400, "invalid_request");
	}

	@Test
	void validationErrorsNameTheFields() throws Exception {
		mvc.perform(post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"x\",\"password\":\"y\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.email").isNotEmpty())
			.andExpect(jsonPath("$.fields.password").isNotEmpty());
	}

	@Test
	void apiDescriptionIsPublic() throws Exception {
		mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
			.andExpect(jsonPath("$.paths['/api/v1/links/{id}/stats']").exists());
	}
}
