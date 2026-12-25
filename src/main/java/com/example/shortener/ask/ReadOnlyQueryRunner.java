package com.example.shortener.ask;

import java.util.List;

import com.example.shortener.common.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Runs SQL that passed {@link SqlGuard}. Written in part 9; until then it runs nothing. */
@Component
class ReadOnlyQueryRunner {

	QueryResult run(String safeSql, long userId) {
		throw new ApiException(HttpStatus.NOT_IMPLEMENTED, "guard_not_implemented",
				"The read-only query runner is not written yet, so nothing is executed");
	}

	record QueryResult(List<String> columns, List<List<Object>> rows) {
	}
}
