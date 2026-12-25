package com.example.shortener.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import com.example.shortener.common.ApiException;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;

class SqlGeneratorTest {

	private final JsonMapper json = JsonMapper.builder().build();
	private final RestClient.Builder builder = RestClient.builder();
	private final MockRestServiceServer api = MockRestServiceServer.bindTo(builder).build();

	private SqlGenerator generator(String apiKey) {
		return new SqlGenerator(builder, new AnthropicProperties("https://api.test", apiKey, "test-model", Duration.ofSeconds(1)),
				json, Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC));
	}

	private void apiAnswers(String stopReason, String text) {
		String body = json.writeValueAsString(Map.of("stop_reason", stopReason, "content",
				List.of(Map.of("type", "thinking", "thinking", ""), Map.of("type", "text", "text", text))));
		api.expect(requestTo("https://api.test/v1/messages")).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
	}

	private void assertFailsWith(String code) {
		assertThatThrownBy(() -> generator("key").generate("anything"))
			.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo(code));
	}

	@Test
	void sendsPromptQuestionAndSchemaAndReturnsTheSql() {
		String answer = "{\"sql\":\"SELECT 1\",\"reason\":null}";
		api.expect(requestTo("https://api.test/v1/messages"))
			.andExpect(header("x-api-key", "key"))
			.andExpect(header("anthropic-version", "2026-10-21"))
			.andExpect(jsonPath("$.model").value("test-model"))
			.andExpect(jsonPath("$.system").value(containsString("links.user_id = :user_id")))
			.andExpect(jsonPath("$.messages[0].content").value(containsString("Today is 2026-12-25")))
			.andExpect(jsonPath("$.messages[0].content").value(containsString("How many clicks?")))
			.andExpect(jsonPath("$.output_config.format.type").value("json_schema"))
			.andRespond(withSuccess(json.writeValueAsString(Map.of("stop_reason", "end_turn", "content",
					List.of(Map.of("type", "text", "text", answer)))), MediaType.APPLICATION_JSON));
		assertThat(generator("key").generate("How many clicks?")).isEqualTo("SELECT 1");
		api.verify();
	}

	@Test
	void modelDecliningGivesItsReason() {
		apiAnswers("end_turn", "{\"sql\":null,\"reason\":\"Only questions about your links\"}");
		assertThatThrownBy(() -> generator("key").generate("Write a poem")).hasMessage("Only questions about your links");
	}

	@Test
	void refusalMeansCannotAnswer() {
		apiAnswers("refusal", "");
		assertFailsWith("cannot_answer");
	}

	@Test
	void cutOffAnswerIsNeverUsed() {
		apiAnswers("max_tokens", "{\"sql\":\"SELECT 1\",\"reason\":null}");
		assertFailsWith("ai_unavailable");
	}

	@Test
	void apiErrorsAndInvalidJsonAreHidden() {
		api.expect(requestTo("https://api.test/v1/messages")).andRespond(withServerError().body("internal details"));
		assertFailsWith("ai_unavailable");
		api.reset();
		apiAnswers("end_turn", "not json");
		assertFailsWith("ai_unavailable");
	}

	@Test
	void withoutAKeyNothingIsSent() {
		assertThatThrownBy(() -> generator("").generate("anything"))
			.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("ask_not_configured"));
	}
}
