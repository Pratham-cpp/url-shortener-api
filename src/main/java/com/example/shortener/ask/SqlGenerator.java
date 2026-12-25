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
import java.util.Set;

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
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks Google Gemini to turn a question into SQL, with a plain HTTP call to the Interactions API.
 * What comes back is untrusted text: only {@link SqlGuard} decides whether it may run.
 */
@Component
class SqlGenerator {

	private static final Logger log = LoggerFactory.getLogger(SqlGenerator.class);

	/** Error codes for a question that a safety filter blocked. */
	private static final Set<String> BLOCKED = Set.of("safety", "jailbreak", "prohibited_content", "blocklist");

	/** Structured outputs: the API makes the answer match this JSON schema. */
	private static final Map<String, Object> ANSWER_SCHEMA = Map.of(
			"type", "object",
			"properties", Map.of(
					"sql", Map.of("type", List.of("string", "null"), "description", "One SELECT statement, or null"),
					"reason", Map.of("type", List.of("string", "null"), "description", "Why there is no SQL, or null")),
			"required", List.of("sql", "reason"),
			"additionalProperties", false);

	private final RestClient http;
	private final GeminiProperties props;
	private final JsonMapper json;
	private final Clock clock;
	private final String systemPrompt;

	@Autowired
	SqlGenerator(GeminiProperties props, JsonMapper json, Clock clock) {
		this(RestClient.builder().requestFactory(requestFactory(props.timeout())), props, json, clock);
	}

	SqlGenerator(RestClient.Builder builder, GeminiProperties props, JsonMapper json, Clock clock) {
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
				"system_instruction", systemPrompt,
				"input", message,
				"generation_config", Map.of("thinking_level", "low"), // short, well defined task: favour a quick answer
				"response_format", Map.of("type", "text", "mime_type", "application/json", "schema", ANSWER_SCHEMA),
				"store", false); // we never continue a conversation, so Google need not keep it for us
		try {
			return http.post().uri("/v1beta/interactions")
				.header("x-goog-api-key", props.apiKey())
				.header("Api-Revision", "2026-05-20")
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.retrieve()
				.body(JsonNode.class);
		}
		catch (RestClientResponseException e) {
			throw translate(e);
		}
		catch (RestClientException e) {
			log.error("Gemini API call failed: {}", e.getMessage());
			throw unavailable();
		}
	}

	/** The details are for our log, not for the caller. */
	private ApiException translate(RestClientResponseException e) {
		if (e.getStatusCode().value() == 429) {
			log.warn("Gemini API limit reached");
			return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ai_limit_reached",
					"Too many questions for the free AI plan right now, please try again later");
		}
		if (e.getStatusCode().value() == 400 && BLOCKED.contains(errorCode(e.getResponseBodyAsString()))) {
			return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "cannot_answer", "This question cannot be answered");
		}
		log.error("Gemini API call failed: {}", e.getMessage());
		return unavailable();
	}

	private String errorCode(String body) {
		try {
			return json.readTree(body).path("error").path("code").asString("");
		}
		catch (JacksonException e) {
			return "";
		}
	}

	private JsonNode parseAnswer(JsonNode response) {
		String status = response == null ? "" : response.path("status").asString("");
		if (!status.equals("completed")) {
			// For example incomplete: the JSON may be cut short.
			log.error("Unexpected status from the Gemini API: {}", status);
			throw unavailable();
		}
		StringBuilder text = new StringBuilder();
		for (JsonNode step : response.path("steps")) { // other steps hold the model's thinking
			if (step.path("type").asString("").equals("model_output")) {
				for (JsonNode part : step.path("content")) {
					text.append(part.path("text").asString(""));
				}
			}
		}
		try {
			return json.readTree(text.toString());
		}
		catch (JacksonException e) {
			log.error("The Gemini API returned text that is not JSON");
			throw unavailable();
		}
	}

	private static ApiException unavailable() {
		return new ApiException(HttpStatus.BAD_GATEWAY, "ai_unavailable", "The question could not be processed, please try again");
	}
}
