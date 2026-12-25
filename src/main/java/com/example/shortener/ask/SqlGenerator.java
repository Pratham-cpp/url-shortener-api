package com.example.shortener.ask;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.example.shortener.common.ApiException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks Claude to turn a question into SQL, with a plain HTTP call to the Messages API.
 * What comes back is untrusted text: only {@link SqlGuard} decides whether it may run.
 */
@Component
class SqlGenerator {

	private static final Logger log = LoggerFactory.getLogger(SqlGenerator.class);

	/** Structured outputs: the API makes the answer match this JSON schema. */
	private static final Map<String, Object> ANSWER_SCHEMA = Map.of(
			"type", "object",
			"properties", Map.of(
					"sql", Map.of("type", List.of("string", "null"), "description", "One SELECT statement, or null"),
					"reason", Map.of("type", List.of("string", "null"), "description", "Why there is no SQL, or null")),
			"required", List.of("sql", "reason"),
			"additionalProperties", false);

	private final RestClient http;
	private final AnthropicProperties props;
	private final JsonMapper json;
	private final Clock clock;
	private final String systemPrompt;

	@Autowired
	SqlGenerator(AnthropicProperties props, JsonMapper json, Clock clock) {
		this(RestClient.builder().requestFactory(requestFactory(props.timeout())), props, json, clock);
	}

	SqlGenerator(RestClient.Builder builder, AnthropicProperties props, JsonMapper json, Clock clock) {
		this.http = builder.baseUrl(props.baseUrl()).build();
		this.props = props;
		this.json = json;
		this.clock = clock;
		try {
			this.systemPrompt = new ClassPathResource("prompts/text-to-sql.txt").getContentAsString(StandardCharsets.UTF_8);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static JdkClientHttpRequestFactory requestFactory(Duration timeout) {
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
		factory.setReadTimeout(timeout);
		return factory;
	}

	/** Returns the SQL, or fails with 422 if the question cannot be answered from the data. */
	String generate(String question) {
		if (!props.isConfigured()) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ask_not_configured", "Questions are not enabled on this server");
		}
		JsonNode answer = parseAnswer(call(question));
		String sql = answer.path("sql").asString("");
		if (sql.isBlank()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "cannot_answer",
					answer.path("reason").asString("This question cannot be answered from your link data"));
		}
		return sql;
	}

	private JsonNode call(String question) {
		// The date goes next to the question, so the system prompt stays the same for every request.
		String message = "Today is %s (UTC).\n\n<question>\n%s\n</question>".formatted(LocalDate.now(clock), question);
		Map<String, Object> body = Map.of(
				"model", props.model(),
				"max_tokens", 8000, // includes the model's own thinking, so well above the size of a query
				"system", systemPrompt,
				"messages", List.of(Map.of("role", "user", "content", message)),
				"output_config", Map.of(
						"effort", "low", // short, well defined task: favour a quick answer
						"format", Map.of("type", "json_schema", "schema", ANSWER_SCHEMA)),
				// If a safety filter wrongly declines, the API retries on another model by itself.
				"fallbacks", "default");
		try {
			return http.post().uri("/v1/messages")
				.header("x-api-key", props.apiKey())
				.header("anthropic-version", "2026-10-21")
				.header("anthropic-beta", "server-side-fallback-2026-07-01")
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.retrieve()
				.body(JsonNode.class);
		}
		catch (RestClientException e) {
			// The details are for us, not for the caller.
			log.error("Anthropic API call failed: {}", e.getMessage());
			throw unavailable();
		}
	}

	private JsonNode parseAnswer(JsonNode response) {
		String stopReason = response == null ? "" : response.path("stop_reason").asString("");
		if (stopReason.equals("refusal")) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "cannot_answer", "This question cannot be answered");
		}
		if (!stopReason.equals("end_turn")) {
			// For example max_tokens or schema_enforcement_failed: the JSON may be cut short.
			log.error("Unexpected stop reason from the Anthropic API: {}", stopReason);
			throw unavailable();
		}
		String text = "";
		for (JsonNode block : response.path("content")) {
			if (block.path("type").asString("").equals("text")) {
				text = block.path("text").asString(""); // the answer is the last text block
			}
		}
		try {
			return json.readTree(text);
		}
		catch (JacksonException e) {
			log.error("The Anthropic API returned text that is not JSON");
			throw unavailable();
		}
	}

	private static ApiException unavailable() {
		return new ApiException(HttpStatus.BAD_GATEWAY, "ai_unavailable", "The question could not be processed, please try again");
	}
}
