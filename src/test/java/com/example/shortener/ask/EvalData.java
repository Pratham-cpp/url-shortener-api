package com.example.shortener.ask;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.json.JsonMapper;

/** Loads the evaluation questions and data, and compares answers. */
final class EvalData {

	/** Either {@code refused}, or the rows the answer must contain. */
	record Question(String question, boolean refused, boolean ordered, List<List<String>> expected, String referenceSql) {

		boolean matches(List<List<Object>> actual) {
			return normalise(actual).equals(normalise(expected));
		}

		/**
		 * Column names never matter. Column order does not either, because the question rarely fixes it.
		 * Row order matters only if the question asks for one.
		 */
		private List<String> normalise(List<? extends List<?>> rows) {
			List<String> result = new ArrayList<>();
			for (List<?> row : rows) {
				result.add(row.stream().map(EvalData::text).sorted().toList().toString());
			}
			if (!ordered) {
				result.sort(Comparator.naturalOrder());
			}
			return result;
		}
	}

	private EvalData() {
	}

	/** 10, 10.0 and "10" are the same answer. */
	private static String text(Object value) {
		String text = String.valueOf(value);
		try {
			return new BigDecimal(text).stripTrailingZeros().toPlainString();
		}
		catch (NumberFormatException e) {
			return text;
		}
	}

	private static String read(String file) throws IOException {
		return new ClassPathResource("ai-eval/" + file).getContentAsString(StandardCharsets.UTF_8);
	}

	static List<Question> questions(JsonMapper json) throws IOException {
		return List.of(json.readValue(read("questions.json"), Question[].class));
	}

	/** Creates the evaluated user with fixed data, plus a noisy neighbour whose data must never show up. */
	static long seed(JdbcTemplate jdbc) throws IOException {
		jdbc.update("DELETE FROM click_events WHERE link_id IN (SELECT id FROM links WHERE short_code LIKE 'ev-%')");
		jdbc.update("DELETE FROM links WHERE short_code LIKE 'ev-%'");
		long user = user(jdbc);
		long neighbour = user(jdbc);
		jdbc.update(read("seed.sql"), user, user, user, user, user);
		for (String line : read("clicks.csv").lines().skip(1).toList()) {
			String[] field = line.split(",", -1);
			click(jdbc, field[0], field[1], emptyToNull(field[2]), emptyToNull(field[3]), field[4]);
		}
		jdbc.update("INSERT INTO links (user_id, short_code, original_url, created_at) VALUES (?, 'ev-neighbour', 'https://n.example', '2026-11-01T00:00Z')", neighbour);
		for (int i = 0; i < 50; i++) {
			click(jdbc, "ev-neighbour", "2026-11-10T10:00:00Z", "JP", "search.example", "Firefox/140");
		}
		return user;
	}

	private static long user(JdbcTemplate jdbc) {
		return jdbc.queryForObject("INSERT INTO users (email, password_hash) VALUES (gen_random_uuid() || '@eval.example', 'x') RETURNING id", Long.class);
	}

	private static void click(JdbcTemplate jdbc, String code, String at, String country, String referrer, String userAgent) {
		jdbc.update("INSERT INTO click_events (link_id, clicked_at, country, referrer, user_agent) SELECT id, ?, ?, ?, ? FROM links WHERE short_code = ?",
				Timestamp.from(OffsetDateTime.parse(at).toInstant()), country, referrer, userAgent, code);
	}

	private static String emptyToNull(String text) {
		return text.isEmpty() ? null : text;
	}
}
