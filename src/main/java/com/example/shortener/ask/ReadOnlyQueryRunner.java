package com.example.shortener.ask;

import java.util.List;

import javax.sql.DataSource;

import com.example.shortener.common.ApiException;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Runs SQL that passed {@link SqlGuard}. This is the second wall: even if the guard has a hole, the
 * database itself must refuse to do harm.
 */
@Component
class ReadOnlyQueryRunner {

	/** Connects as the restricted user. Absent until ANALYTICS_DATABASE_USER is set. */
	private final ObjectProvider<DataSource> analyticsDatabase;

	ReadOnlyQueryRunner(@Qualifier("analyticsDataSource") ObjectProvider<DataSource> analyticsDatabase) {
		this.analyticsDatabase = analyticsDatabase;
	}

	QueryResult run(String safeSql, long userId) {
		// TODO 1: Get the data source. If it is absent, refuse. Never fall back to the main one.
		// TODO 2: Open a read-only transaction (TransactionTemplate with setReadOnly(true)).
		// TODO 3: Set a statement timeout of a few seconds, for this transaction only.
		// TODO 4: Run the query with NamedParameterJdbcTemplate, binding "user_id" to userId.
		// TODO 5: Turn the result set into column names and rows.
		// A DataAccessException thrown here becomes a clean "query_failed" answer in AskService.
		throw new ApiException(HttpStatus.NOT_IMPLEMENTED, "guard_not_implemented",
				"The read-only query runner is not written yet, so nothing is executed");
	}

	record QueryResult(List<String> columns, List<List<Object>> rows) {
	}
}
