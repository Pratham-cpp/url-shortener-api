package com.example.shortener.ask;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Stores every question, the SQL the model wrote, and the outcome, including refused ones. */
@Component
class QueryAuditLog {

	private static final Logger log = LoggerFactory.getLogger(QueryAuditLog.class);

	private final JdbcTemplate jdbc;

	QueryAuditLog(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	void record(long userId, String question, String sql, String outcome, String detail, long durationMs) {
		try {
			jdbc.update("INSERT INTO query_audit_log (user_id, question, generated_sql, outcome, detail, duration_ms) VALUES (?, ?, ?, ?, ?, ?)",
					userId, withoutNul(question), withoutNul(sql), outcome, withoutNul(detail), durationMs);
		}
		catch (DataAccessException e) {
			log.error("Could not write the query audit log for user {}, outcome {}: {}", userId, outcome, e.toString());
		}
	}

	/** PostgreSQL text cannot hold the NUL character, and a question must not escape the log with one. */
	private static String withoutNul(String text) {
		return text == null ? null : text.replace("\0", "");
	}
}
