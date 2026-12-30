package com.example.shortener.ask;

import java.sql.ResultSetMetaData;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import com.example.shortener.common.ApiException;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs SQL that passed {@link SqlGuard}. This is the second wall: even if the guard has a hole, the
 * database itself must refuse to do harm. The permissions are in V6__create_analytics_reader.sql.
 */
@Component
class ReadOnlyQueryRunner {

	/** Connects as the restricted user. Absent until ANALYTICS_DATABASE_USER is set. */
	private final ObjectProvider<DataSource> analyticsDatabase;

	ReadOnlyQueryRunner(@Qualifier("analyticsDataSource") ObjectProvider<DataSource> analyticsDatabase) {
		this.analyticsDatabase = analyticsDatabase;
	}

	/** A DataAccessException thrown here becomes a clean "query_failed" answer in AskService. */
	QueryResult run(String safeSql, long userId) {
		DataSource database = analyticsDatabase.getIfAvailable();
		if (database == null) {
			// Never fall back to the main database user, which may change and read everything.
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ask_not_configured", "Questions are not enabled on this server");
		}
		NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(database);
		TransactionTemplate transaction = new TransactionTemplate(new JdbcTransactionManager(database));
		transaction.setReadOnly(true);
		return transaction.execute(status -> {
			// "true" means: only until this transaction ends, because the connection is used again.
			// app.user_id is what the row level security policies compare with.
			jdbc.queryForList("SELECT set_config('statement_timeout', '3s', true), set_config('app.user_id', :user_id, true)",
					Map.of("user_id", Long.toString(userId)));
			return jdbc.query(safeSql, Map.of("user_id", userId), rows -> {
				ResultSetMetaData meta = rows.getMetaData();
				List<String> columns = new ArrayList<>();
				for (int i = 1; i <= meta.getColumnCount(); i++) {
					columns.add(meta.getColumnLabel(i));
				}
				List<List<Object>> result = new ArrayList<>();
				while (rows.next()) {
					List<Object> row = new ArrayList<>(); // may contain null, which List.of refuses
					for (int i = 1; i <= columns.size(); i++) {
						row.add(forJson(rows.getObject(i), meta.getColumnTypeName(i)));
					}
					result.add(row);
				}
				return new QueryResult(columns, result);
			});
		});
	}

	/** Numbers and booleans stay as they are, everything else becomes text that reads the same in any time zone. */
	private static Object forJson(Object value, String type) {
		return switch (value) {
			case null -> null;
			case Number number -> number;
			case Boolean bool -> bool;
			case Timestamp time when type.equals("timestamptz") -> time.toInstant().toString();
			case Timestamp time -> time.toLocalDateTime().toString();
			default -> value.toString();
		};
	}

	record QueryResult(List<String> columns, List<List<Object>> rows) {
	}
}
