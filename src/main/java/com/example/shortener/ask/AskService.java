package com.example.shortener.ask;

import com.example.shortener.ask.ReadOnlyQueryRunner.QueryResult;

import org.springframework.stereotype.Service;

/** Question in, rows out: generate, then check, then run. There is no path around the check. */
@Service
class AskService {

	private final SqlGenerator generator;
	private final SqlGuard guard;
	private final ReadOnlyQueryRunner runner;

	AskService(SqlGenerator generator, SqlGuard guard, ReadOnlyQueryRunner runner) {
		this.generator = generator;
		this.guard = guard;
		this.runner = runner;
	}

	Answer ask(long userId, String question) {
		String safeSql = guard.check(generator.generate(question));
		return new Answer(safeSql, runner.run(safeSql, userId));
	}

	record Answer(String sql, QueryResult result) {
	}
}
