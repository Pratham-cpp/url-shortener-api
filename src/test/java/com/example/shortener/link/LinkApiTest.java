package com.example.shortener.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.example.shortener.IntegrationTest;
import com.example.shortener.TestUsers;
import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@Isolated("one test predicts the next value of the shared short code sequence")
@IntegrationTest
class LinkApiTest {

	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcTemplate jdbc;

	String bearer;

	@BeforeEach
	void signup() throws Exception {
		bearer = TestUsers.signup(mvc);
	}

	private ResultActions create(String auth, String json) throws Exception {
		return mvc.perform(post("/api/v1/links").header("Authorization", auth)
			.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private int createAndGetId(String auth) throws Exception {
		return JsonPath.read(create(auth, "{\"url\":\"https://example.com\"}").andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private static String alias() {
		return "a-" + UUID.randomUUID().toString().substring(0, 20);
	}

	@Test
	void createsALinkWithAGeneratedCode() throws Exception {
		create(bearer, "{\"url\":\"https://example.com/page\"}").andExpect(status().isCreated())
			.andExpect(jsonPath("$.shortCode").value(matchesPattern("[0-9A-Za-z]{5,}")))
			.andExpect(jsonPath("$.shortUrl").value(matchesPattern("http://sho\\.rt/[0-9A-Za-z]{5,}")))
			.andExpect(jsonPath("$.originalUrl").value("https://example.com/page"))
			.andExpect(jsonPath("$.active").value(true));
	}

	@Test
	void customAliasWorksOnceThenConflicts() throws Exception {
		String json = "{\"url\":\"https://example.com\",\"alias\":\"%s\"}".formatted(alias());
		create(bearer, json).andExpect(status().isCreated());
		create(TestUsers.signup(mvc), json).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("alias_taken"));
	}

	@Test
	void reservedAndMalformedAliasesAreRejected() throws Exception {
		create(bearer, "{\"url\":\"https://example.com\",\"alias\":\"actuator\"}").andExpect(status().isConflict());
		create(bearer, "{\"url\":\"https://example.com\",\"alias\":\"a/b c\"}").andExpect(status().isBadRequest());
		create(bearer, "{\"url\":\"https://example.com\",\"alias\":\"ab\"}").andExpect(status().isBadRequest());
	}

	@Test
	void generatedCodeSkipsAnAliasThatAlreadyUsesIt() throws Exception {
		// Look at the sequence, then claim the next few codes as aliases before they are generated.
		long last = jdbc.queryForObject("SELECT nextval('short_code_seq')", Long.class);
		for (int i = 1; i <= 3; i++) {
			create(bearer, "{\"url\":\"https://example.com\",\"alias\":\"%s\"}".formatted(Base62.encode(last + i)))
				.andExpect(status().isCreated());
		}
		String body = create(bearer, "{\"url\":\"https://example.com\"}").andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		assertThat(JsonPath.<String>read(body, "$.shortCode")).isEqualTo(Base62.encode(last + 4));
	}

	@Test
	void badUrlsAndPastExpiryAreRejected() throws Exception {
		create(bearer, "{\"url\":\"javascript:alert(1)\"}").andExpect(status().isBadRequest());
		create(bearer, "{\"url\":\"http://internal.example\"}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("invalid_url"));
		create(bearer, "{\"url\":\"https://example.com\",\"expiresAt\":\"2020-01-01T00:00:00Z\"}")
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_expiry"));
	}

	@Test
	void listIsPaginatedNewestFirstAndCapped() throws Exception {
		int first = createAndGetId(bearer);
		int second = createAndGetId(bearer);
		int third = createAndGetId(bearer);
		mvc.perform(get("/api/v1/links?page=0&size=2").header("Authorization", bearer)).andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(2)))
			.andExpect(jsonPath("$.items[0].id").value(third))
			.andExpect(jsonPath("$.items[1].id").value(second))
			.andExpect(jsonPath("$.totalItems").value(3))
			.andExpect(jsonPath("$.totalPages").value(2));
		mvc.perform(get("/api/v1/links?page=1&size=2").header("Authorization", bearer))
			.andExpect(jsonPath("$.items[0].id").value(first));
		mvc.perform(get("/api/v1/links?size=1000").header("Authorization", bearer)).andExpect(jsonPath("$.size").value(50));
		mvc.perform(get("/api/v1/links?page=-1").header("Authorization", bearer)).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/links?size=0").header("Authorization", bearer)).andExpect(status().isBadRequest());
	}

	@Test
	void usersCannotSeeOrDeactivateEachOthersLinks() throws Exception {
		int id = createAndGetId(bearer);
		String other = TestUsers.signup(mvc);
		mvc.perform(get("/api/v1/links").header("Authorization", other)).andExpect(jsonPath("$.items", hasSize(0)));
		mvc.perform(delete("/api/v1/links/" + id).header("Authorization", other)).andExpect(status().isNotFound());
		mvc.perform(delete("/api/v1/links/" + id).header("Authorization", bearer)).andExpect(status().isNoContent());
		mvc.perform(get("/api/v1/links").header("Authorization", bearer)).andExpect(jsonPath("$.items[0].active").value(false));
	}

	@Test
	void creatingNeedsALogin() throws Exception {
		mvc.perform(post("/api/v1/links").contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"https://example.com\"}"))
			.andExpect(status().isUnauthorized());
	}
}
