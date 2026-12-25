package com.example.shortener.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import com.example.shortener.common.ApiException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;

class SqlGeneratorTest {

	private final JsonMapper json = JsonMapper.builder().build();
	private final RestClient.Builder builder = RestClient.builder();
	private final MockRestServiceServer api = MockRestServiceServer.bindTo(builder).build();

	private SqlGenerator generator(String apiKey) {
		return new SqlGenerator(builder, new GeminiProperties("https://api.test", apiKey, "test-model", Duration.ofSeconds(1)),
				json, Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC));
	}

	private String response(String status, String text) {
		return json.writeValueAsString(Map.of("status", status, "steps", List.of(
				Map.of("type", "thought", "signature", "abc"),
				Map.of("type", "model_output", "content", List.of(Map.of("type", "text", "text", text))))));
	}

	private void apiAnswers(String status, String text) {
		api.expect(requestTo("https://api.test/v1beta/interactions"))
			.andRespond(withSuccess(response(status, text), MediaType.APPLICATION_JSON));
	}

	private void assertFailsWith(String code) {
		assertThatThrownBy(() -> generator("key").generate("anything"))
			.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo(code));
	}

	@Test
	void sendsPromptQuestionAndSchemaAndReturnsTheSql() {
		String answer = "{\"sql\":\"SELECT 1\",\"reason\":null}";
		api.expect(requestTo("https://api.test/v1beta/interactions"))
			.andExpect(header("x-goog-api-key", "key"))
			.andExpect(jsonPath("$.model").value("test-model"))
			.andExpect(jsonPath("$.system_instruction").value(containsString("links.user_id = :user_id")))
			.andExpect(jsonPath("$.input").value(containsString("Today is 2026-12-25")))
			.andExpect(jsonPath("$.input").value(containsString("How many clicks?")))
			.andExpect(jsonPath("$.response_format.mime_type").value("application/json"))
			.andExpect(jsonPath("$.response_format.schema.required[0]").value("sql"))
			.andExpect(jsonPath("$.store").value(false))
			.andRespond(withSuccess(response("completed", answer), MediaType.APPLICATION_JSON));
		assertThat(generator("key").generate("How many clicks?")).isEqualTo("SELECT 1");
		api.verify();
	}

	@Test
	void modelDecliningGivesItsReason() {
		apiAnswers("completed", "{\"sql\":null,\"reason\":\"Only questions about your links\"}");
		assertThatThrownBy(() -> generator("key").generate("Write a poem")).hasMessage("Only questions about your links");
	}

	private void apiFails(HttpStatus status, String body) {
		api.expect(requestTo("https://api.test/v1beta/interactions"))
			.andRespond(withStatus(status).body(body).contentType(MediaType.APPLICATION_JSON));
	}

	@Test
	void blockedQuestionMeansCannotAnswer() {
		apiFails(HttpStatus.BAD_REQUEST, "{\"error\":{\"code\":\"safety\",\"message\":\"Request blocked\"}}");
		assertFailsWith("cannot_answer");
	}

	@Test
	void otherBadRequestsAreOurFaultAndNotTheQuestions() {
		apiFails(HttpStatus.BAD_REQUEST, "{\"error\":{\"code\":\"invalid_request\",\"message\":\"internal details\"}}");
		assertFailsWith("ai_unavailable");
	}

	@Test
	void usedUpFreeLimitIsExplained() {
		apiFails(HttpStatus.TOO_MANY_REQUESTS, "{}");
		assertFailsWith("ai_limit_reached");
	}

	@Test
	void cutOffAnswerIsNeverUsed() {
		apiAnswers("incomplete", "{\"sql\":\"SELECT 1\",\"reason\":null}");
		assertFailsWith("ai_unavailable");
	}

	@Test
	void apiErrorsAndInvalidJsonAreHidden() {
		api.expect(requestTo("https://api.test/v1beta/interactions")).andRespond(withServerError().body("internal details"));
		assertFailsWith("ai_unavailable");
		api.reset();
		apiAnswers("completed", "not json");
		assertFailsWith("ai_unavailable");
	}

	@Test
	void withoutAKeyNothingIsSent() {
		assertThatThrownBy(() -> generator("").generate("anything"))
			.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("ask_not_configured"));
	}
}
