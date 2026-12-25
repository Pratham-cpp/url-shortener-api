package com.example.shortener.ask;

import com.example.shortener.ask.ReadOnlyQueryRunner.QueryResult;
import com.example.shortener.common.ApiException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Question in, rows out: generate, then check, then run. There is no path around the check. */
@Service
class AskService {

	private static final Logger log = LoggerFactory.getLogger(AskService.class);

	private final SqlGenerator generator;
	private final SqlGuard guard;
	private final ReadOnlyQueryRunner runner;
	private final QueryAuditLog audit;

	AskService(SqlGenerator generator, SqlGuard guard, ReadOnlyQueryRunner runner, QueryAuditLog audit) {
		this.generator = generator;
		this.guard = guard;
		this.runner = runner;
		this.audit = audit;
	}

	Answer ask(long userId, String question) {
		long start = System.nanoTime();
		String sql = null;
		String outcome = "internal_error";
		String detail = null;
		try {
			sql = generator.generate(question);
			String safeSql = guard.check(sql);
			QueryResult result = runner.run(safeSql, userId);
			outcome = "answered";
			detail = result.rows().size() + " rows";
			return new Answer(safeSql, result);
		}
		catch (ApiException e) {
			outcome = e.getCode();
			detail = e.getMessage();
			throw e.with("sql", sql); // show the user what was refused
		}
		catch (DataAccessException e) {
			// Timeout, missing permission, or SQL that parses but makes no sense to PostgreSQL.
			log.warn("Generated query failed: {}", e.getMessage());
			outcome = "query_failed";
			detail = e.getMessage();
			throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, outcome,
					"The generated query could not be run. Try asking in a different way.").with("sql", sql);
		}
		finally {
			audit.record(userId, question, sql, outcome, detail, (System.nanoTime() - start) / 1_000_000);
		}
	}

	record Answer(String sql, QueryResult result) {
	}
}
