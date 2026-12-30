package com.example.shortener.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import com.example.shortener.IntegrationTest;
import com.example.shortener.common.ApiException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/** Runs harmful SQL without the guard, to prove that the database refuses it too. */
@IntegrationTest
class ReadOnlyQueryRunnerTest {

	@Autowired
	ReadOnlyQueryRunner runner;
	@Autowired
	JdbcTemplate jdbc;

	private long user;
	private String code;

	@BeforeEach
	void twoUsersWithOneClickedLinkEach() {
		newUserWithClick();
		user = newUserWithClick();
		code = jdbc.queryForObject("SELECT short_code FROM links WHERE user_id = ?", String.class, user);
	}

	private long newUserWithClick() {
		long id = jdbc.queryForObject("INSERT INTO users (email, password_hash) VALUES (gen_random_uuid() || '@run.example', 'x') RETURNING id", Long.class);
		long link = jdbc.queryForObject("INSERT INTO links (user_id, short_code, original_url) VALUES (?, 'run-' || ?, 'https://r.example') RETURNING id", Long.class, id, id);
		jdbc.update("INSERT INTO click_events (link_id, clicked_at) VALUES (?, now())", link);
		return id;
	}

	@Test
	void theUserIdParameterIsBound() {
		var result = runner.run("SELECT l.short_code AS code, l.expires_at FROM links l WHERE l.user_id = :user_id", user);
		assertThat(result.columns()).containsExactly("code", "expires_at");
		assertThat(result.rows()).hasSize(1);
		assertThat(result.rows().getFirst()).containsExactly(code, null);
	}

	@Test
	void datesDoNotDependOnTheServersTimeZone() {
		var row = runner.run("""
				SELECT x, x AT TIME ZONE 'UTC', (x AT TIME ZONE 'UTC')::date, 1.5, true
				FROM (SELECT timestamptz '2026-11-01 23:30:00Z' AS x) t""", user).rows().getFirst();
		assertThat(row).containsExactly("2026-11-01T23:30:00Z", "2026-11-01T23:30", "2026-11-01", new java.math.BigDecimal("1.5"), true);
	}

	@Test
	void otherUsersRowsAreInvisibleEvenWithoutAnyFilter() {
		assertThat(runner.run("SELECT short_code FROM links", user).rows()).isEqualTo(List.of(List.of(code)));
		assertThat(runner.run("SELECT count(*) FROM click_events", user).rows()).isEqualTo(List.of(List.of(1L)));
	}

	@ParameterizedTest
	@ValueSource(strings = { "DELETE FROM links", "UPDATE links SET is_active = false",
			"INSERT INTO click_events (link_id, clicked_at) VALUES (1, now())", "DROP TABLE links", "CREATE TABLE x (id int)",
			"SELECT email FROM users", "SELECT question FROM query_audit_log", "SELECT token_hash FROM refresh_tokens",
			"SELECT click_count FROM daily_link_stats", "SELECT pg_read_file('/etc/passwd')", "SELECT nextval('short_code_seq')" })
	void theDatabaseRefusesWritesAndOtherTables(String sql) {
		assertThatThrownBy(() -> runner.run(sql, user)).isInstanceOf(DataAccessException.class);
	}

	@Test
	void slowQueriesAreCancelled() {
		long start = System.nanoTime();
		assertThatThrownBy(() -> runner.run("SELECT pg_sleep(30)", user)).isInstanceOf(DataAccessException.class);
		assertThat((System.nanoTime() - start) / 1_000_000_000).isLessThan(10);
	}

	@Test
	void withoutTheReadOnlyUserNothingRuns() {
		var unconfigured = new ReadOnlyQueryRunner(new StaticListableBeanFactory().getBeanProvider(DataSource.class));
		assertThatThrownBy(() -> unconfigured.run("SELECT 1", user)).isInstanceOfSatisfying(ApiException.class,
				e -> assertThat(e.getCode()).isEqualTo("ask_not_configured"));
	}
}
