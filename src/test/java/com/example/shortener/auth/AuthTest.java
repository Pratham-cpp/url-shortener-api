package com.example.shortener.auth;

import static com.example.shortener.TestUsers.PASSWORD;
import static com.example.shortener.TestUsers.credentials;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;

import com.example.shortener.IntegrationTest;
import com.example.shortener.TestUsers;
import com.example.shortener.user.UserRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class AuthTest {

	/** Any path that needs a login. A valid token gets past security and then finds nothing: 404. */
	private static final String PROTECTED = "/api/v1/does-not-exist";

	@Autowired
	MockMvc mvc;
	@Autowired
	UserRepository users;
	@Autowired
	TokenService tokens;

	private ResultActions login(String email, String password) throws Exception {
		return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content(credentials(email, password)));
	}

	private ResultActions signup(String email, String password) throws Exception {
		return mvc.perform(post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
			.content(credentials(email, password)));
	}

	@Test
	void signupThenLoginGivesAWorkingToken() throws Exception {
		String email = TestUsers.uniqueEmail();
		String bearer = TestUsers.signup(mvc, email);
		mvc.perform(get(PROTECTED).header("Authorization", bearer)).andExpect(status().isNotFound());
		login(email.toUpperCase(), PASSWORD).andExpect(status().isOk())
			.andExpect(jsonPath("$.accessToken").isNotEmpty())
			.andExpect(jsonPath("$.tokenType").value("Bearer"));
	}

	@Test
	void passwordIsStoredOnlyAsABcryptHash() throws Exception {
		String email = TestUsers.uniqueEmail();
		TestUsers.signup(mvc, email);
		assertThat(users.findByEmail(email).orElseThrow().getPasswordHash()).startsWith("$2").doesNotContain(PASSWORD);
	}

	@Test
	void wrongPasswordAndUnknownEmailLookTheSame() throws Exception {
		String email = TestUsers.uniqueEmail();
		TestUsers.signup(mvc, email);
		String wrongPassword = login(email, "not the password").andExpect(status().isUnauthorized())
			.andReturn().getResponse().getContentAsString();
		String unknownEmail = login(TestUsers.uniqueEmail(), PASSWORD).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("invalid_credentials"))
			.andReturn().getResponse().getContentAsString();
		String requestId = "\"requestId\":\"[^\"]+\""; // different every time by design
		assertThat(wrongPassword.replaceAll(requestId, "")).isEqualTo(unknownEmail.replaceAll(requestId, ""));
	}

	@Test
	void duplicateEmailIsAConflictWhateverTheCase() throws Exception {
		String email = TestUsers.uniqueEmail();
		signup(email, PASSWORD).andExpect(status().isCreated());
		signup(email.toUpperCase(), PASSWORD).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("email_taken"));
	}

	@Test
	void invalidSignupInputIsRejected() throws Exception {
		signup("not-an-email", PASSWORD).andExpect(status().isBadRequest());
		signup(TestUsers.uniqueEmail(), "short").andExpect(status().isBadRequest());
		signup(TestUsers.uniqueEmail(), "é".repeat(50)).andExpect(status().isBadRequest()); // 100 bytes
	}

	@Test
	void missingTokenIsRejected() throws Exception {
		mvc.perform(get(PROTECTED)).andExpect(status().isUnauthorized());
	}

	@Test
	void expiredTokenIsRejected() throws Exception {
		String expired = tokens.issue(1, Instant.now().minus(Duration.ofDays(1))).accessToken();
		mvc.perform(get(PROTECTED).header("Authorization", "Bearer " + expired)).andExpect(status().isUnauthorized());
	}

	@Test
	void tamperedTokenIsRejected() throws Exception {
		String[] parts = tokens.issue(1).accessToken().split("\\.");
		String otherPayload = tokens.issue(2).accessToken().split("\\.")[1];
		mvc.perform(get(PROTECTED).header("Authorization", "Bearer " + parts[0] + "." + otherPayload + "." + parts[2]))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void corsAllowsOnlyTheUiOrigin() throws Exception {
		mvc.perform(options("/api/v1/auth/login").header("Origin", "http://ui.test")
			.header("Access-Control-Request-Method", "POST"))
			.andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "http://ui.test"));
		mvc.perform(options("/api/v1/auth/login").header("Origin", "http://evil.test")
			.header("Access-Control-Request-Method", "POST")).andExpect(status().isForbidden());
	}
}
