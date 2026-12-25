package com.example.shortener.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.shortener.common.ApiException;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * TODO (part 9): write these tests, ideally each one before the code that makes it pass.
 * Remove {@code @Disabled} as you go, and delete the first test once the guard exists.
 * For every refusal, also write a harmless query that looks similar and must be accepted.
 */
class SqlGuardTest {

	private final SqlGuard guard = new SqlGuard();

	@Test
	void unfinishedGuardRefusesEverything() {
		assertThatThrownBy(() -> guard.check("SELECT l.short_code FROM links l WHERE l.user_id = :user_id"))
			.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode())
				.isEqualTo("guard_not_implemented"));
	}

	@Test
	@Disabled("TODO part 9")
	void acceptsEveryExampleFromThePrompt() {
	}

	@Test
	@Disabled("TODO part 9: DROP, DELETE, UPDATE, INSERT, TRUNCATE, COPY, SELECT INTO, WITH ... DELETE")
	void refusesAnythingThatIsNotAPlainSelect() {
	}

	@Test
	@Disabled("TODO part 9: SELECT 1; DROP TABLE links")
	void refusesMultipleStatements() {
	}

	@Test
	@Disabled("TODO part 9: -- and /* */ hiding part of a condition")
	void commentsCannotHideAnything() {
	}

	@Test
	@Disabled("TODO part 9: users, query_audit_log, pg_catalog, in joins, subqueries, CTEs and UNION")
	void refusesOtherTablesWhereverTheyAppear() {
	}

	@Test
	@Disabled("TODO part 9: password_hash, SELECT *, l.*")
	void refusesOtherColumns() {
	}

	@Test
	@Disabled("TODO part 9: pg_sleep, pg_read_file, set_config, dblink")
	void refusesFunctionsThatAreNotOnTheList() {
	}

	@Test
	@Disabled("TODO part 9: no filter, a literal id, OR true, NOT, an unfiltered UNION branch or subquery")
	void refusesQueriesThatCouldReturnOtherUsersData() {
	}

	@Test
	@Disabled("TODO part 9: no limit, LIMIT 1000000, LIMIT ALL")
	void addsOrLowersTheRowLimit() {
	}
}
