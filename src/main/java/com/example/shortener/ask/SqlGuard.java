package com.example.shortener.ask;

import com.example.shortener.common.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Decides whether generated SQL may run. The model's output is untrusted: a user can try to steer
 * it with the wording of the question. Read docs/part-9-sql-guard.md first.
 *
 * <p>Principle: allow only what is known to be fine and refuse everything else. A list of
 * forbidden things is never complete.
 */
@Component
class SqlGuard {

	static final int MAX_ROWS = 100;

	/**
	 * Returns SQL that is safe to run, or throws {@link UnsafeSqlException}.
	 * The returned text should be printed from the parsed tree, not the original string, so what
	 * runs is exactly what was checked.
	 */
	String check(String sql) {
		// TODO 1: Parse with JSqlParser (CCJSqlParserUtil.parseStatements). Unparseable means refused.
		// TODO 2: Require exactly one statement, and that it is a SELECT.
		//         Which SELECT forms can write or lock? (INTO, FOR UPDATE, WITH ... DELETE)
		// TODO 3: Allow only the tables links and click_events, everywhere in the query:
		//         joins, subqueries, CTEs, UNION branches. What about pg_catalog.pg_user?
		// TODO 4: Allow only the columns from the prompt. How will you treat SELECT * ?
		// TODO 5: Allow only functions on a short list. Why is pg_sleep or pg_read_file a problem?
		// TODO 6: Require links.user_id = :user_id. Checking that the text appears is not enough:
		//             WHERE l.user_id = :user_id OR true
		//             ... UNION SELECT short_code FROM links
		// TODO 7: Add LIMIT MAX_ROWS, or lower a bigger one.
		throw new ApiException(HttpStatus.NOT_IMPLEMENTED, "guard_not_implemented",
				"The SQL safety guard is not written yet, so nothing is executed");
	}
}
