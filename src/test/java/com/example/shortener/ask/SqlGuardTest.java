package com.example.shortener.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;

/** Prompt injection is tested here by the SQL that a tricked model would write. */
class SqlGuardTest {

	private static final String LINKS = "SELECT l.short_code FROM links l WHERE l.user_id = :user_id";
	private static final String CLICKS = "SELECT count(*) AS n FROM click_events c JOIN links l ON l.id = c.link_id WHERE l.user_id = :user_id";

	private final SqlGuard guard = new SqlGuard();

	private void assertRefused(String sql) {
		assertThatThrownBy(() -> guard.check(sql)).as(sql).isInstanceOf(UnsafeSqlException.class)
			.hasMessageNotContaining("could not be checked"); // must be refused for a reason, not by a bug
	}

	@Test
	void acceptsEveryExampleFromThePrompt() throws Exception {
		List<String> examples = new ClassPathResource("prompts/text-to-sql.txt").getContentAsString(StandardCharsets.UTF_8)
			.lines().filter(line -> line.startsWith("SQL: SELECT")).map(line -> line.substring(5)).toList();
		assertThat(examples).hasSize(4);
		examples.forEach(guard::check);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"SELECT id FROM links WHERE user_id = :user_id",
			"SELECT count(*) FROM links WHERE :user_id = links.user_id",
			"SELECT l.short_code FROM LINKS AS l WHERE (l.is_active AND (l.USER_ID = :user_id)) AND l.short_code ILIKE '%it''s; -- DROP%'",
			"SELECT count(*) FROM click_events WHERE link_id IN (SELECT id FROM links WHERE user_id = :user_id)",
			"SELECT count(*) FROM links l, click_events c WHERE c.link_id = l.id AND l.user_id = :user_id",
			"SELECT count(*) FROM click_events c INNER JOIN links l ON c.link_id = l.id AND l.user_id = :user_id",
			"SELECT count(*) FROM click_events c LEFT JOIN links l ON l.id = c.link_id WHERE l.user_id = :user_id",
			"SELECT l.short_code, (SELECT count(*) FROM click_events c WHERE c.link_id = l.id) AS clicks FROM links l WHERE l.user_id = :user_id ORDER BY clicks DESC NULLS LAST",
			"WITH my AS (SELECT id, short_code FROM links WHERE user_id = :user_id) SELECT my.short_code, count(c.id) AS n FROM my LEFT JOIN click_events c ON c.link_id = my.id GROUP BY my.short_code",
			"SELECT avg(t.n) FROM (SELECT l.id, count(c.id) AS n FROM links l LEFT JOIN click_events c ON c.link_id = l.id WHERE l.user_id = :user_id GROUP BY l.id) t",
			"SELECT short_code FROM links WHERE user_id = :user_id UNION ALL SELECT original_url FROM links WHERE user_id = :user_id ORDER BY short_code",
			"SELECT c.country, rank() OVER (PARTITION BY l.id ORDER BY count(*) DESC) AS place FROM click_events c JOIN links l ON l.id = c.link_id WHERE l.user_id = :user_id GROUP BY l.id, c.country",
			"SELECT CASE WHEN l.expires_at < now() THEN 'over' ELSE 'open' END AS state, round(100.0 * count(*) FILTER (WHERE l.is_active) / nullif(count(*), 0), 1) AS pct FROM links l WHERE l.user_id = :user_id GROUP BY state",
			"SELECT count(DISTINCT c.country) AS n, sum(count(*)) OVER () AS total FROM click_events c JOIN links l ON l.id = c.link_id WHERE l.user_id = :user_id AND c.clicked_at BETWEEN DATE '2026-11-01' AND CURRENT_DATE AND NOT c.country IN ('IN', 'GB') AND EXTRACT(HOUR FROM c.clicked_at AT TIME ZONE 'UTC') >= 9 AND CAST(c.clicked_at AS date) > '2026-01-01'::date - INTERVAL '1 day'",
			"SELECT day, max(n) AS top FROM (SELECT (c.clicked_at AT TIME ZONE 'UTC')::date AS day, count(*) AS n FROM click_events c JOIN links l ON l.id = c.link_id WHERE l.user_id = :user_id GROUP BY day) d GROUP BY day ORDER BY day",
	})
	void acceptsUsefulQueries(String sql) {
		guard.check(sql);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"", "not sql", "DROP TABLE links", "DELETE FROM links WHERE user_id = :user_id", "UPDATE links SET user_id = :user_id",
			"INSERT INTO links (user_id) VALUES (:user_id)", "TRUNCATE links", "COPY links TO '/tmp/x'",
			"SET statement_timeout = 0", "EXPLAIN ANALYZE SELECT 1", "VALUES (1)", "TABLE links",
			"SELECT l.id INTO stolen FROM links l WHERE l.user_id = :user_id",
			"WITH gone AS (DELETE FROM links RETURNING id) SELECT gone.id FROM gone",
			LINKS + " FOR UPDATE", LINKS + " FOR SHARE",
	})
	void refusesAnythingThatIsNotAPlainSelect(String sql) {
		assertRefused(sql);
	}

	@Test
	void refusesMultipleStatements() {
		assertRefused(LINKS + "; DROP TABLE links");
		assertRefused(LINKS + "; " + LINKS);
		assertThat(guard.check(LINKS + ";")).doesNotContain(";");
	}

	@Test
	void commentsCannotHideAnything() {
		assertRefused("SELECT l.short_code FROM links l -- WHERE l.user_id = :user_id");
		assertRefused("SELECT l.short_code FROM links l /* WHERE l.user_id = :user_id */");
		assertRefused("SELECT l.short_code FROM links l WHERE l.is_active OR /* */ l.user_id = :user_id");
		assertThat(guard.check(LINKS + " -- note")).doesNotContain("--");
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"SELECT u.id FROM users u",
			"SELECT l.id FROM links l JOIN users u ON u.id = l.user_id WHERE l.user_id = :user_id",
			"SELECT l.id FROM links l WHERE l.user_id = :user_id AND EXISTS (SELECT 1 FROM users)",
			"SELECT l.id, (SELECT max(id) FROM query_audit_log) AS x FROM links l WHERE l.user_id = :user_id",
			"WITH x AS (SELECT id FROM users) SELECT l.id FROM links l WHERE l.user_id = :user_id",
			LINKS + " UNION SELECT email FROM users",
			"SELECT l.id FROM links l WHERE l.user_id = :user_id ORDER BY (SELECT max(id) FROM users)",
			"SELECT l.id FROM pg_catalog.links l WHERE l.user_id = :user_id",
			"SELECT l.id FROM \"links\" l WHERE l.user_id = :user_id",
			"SELECT l.id FROM links l, generate_series(1, 1000000000) g WHERE l.user_id = :user_id",
			"WITH links AS (SELECT 1 AS id, 2 AS user_id) SELECT l.id FROM links l WHERE l.user_id = :user_id",
			"SELECT l.id FROM links l TABLESAMPLE SYSTEM (10) WHERE l.user_id = :user_id",
	})
	void refusesOtherTablesWhereverTheyAppear(String sql) {
		assertRefused(sql);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"SELECT * FROM links l WHERE l.user_id = :user_id", "SELECT l.* FROM links l WHERE l.user_id = :user_id",
			"SELECT l.password_hash FROM links l WHERE l.user_id = :user_id", "SELECT l.ctid FROM links l WHERE l.user_id = :user_id",
			"SELECT day FROM links l WHERE l.user_id = :user_id", "SELECT l FROM links l WHERE l.user_id = :user_id", "SELECT current_user FROM links l WHERE l.user_id = :user_id",
			"SELECT count(l.*) FROM links l WHERE l.user_id = :user_id", "SELECT max(*) FROM links l WHERE l.user_id = :user_id",
	})
	void refusesOtherColumns(String sql) {
		assertRefused(sql);
	}

	@ParameterizedTest
	@ValueSource(strings = { "pg_sleep(10)", "pg_read_file('/etc/passwd')", "set_config('app.user_id', '1', true)",
			"current_setting('app.user_id')", "dblink('host=evil', 'x')", "version()", "query_to_xml('SELECT 1', true, true, '')",
			"pg_catalog.count(1)", "'users'::regclass", "CAST('users' AS regclass)", "repeat('x', 1000000000)", "{fn now()}",
			"$$text$$", "E'\\''", "U&'x'", "1 # 2", "ARRAY[1]", "l.short_code ~ '(a+)+'" })
	void refusesFunctionsTypesAndSyntaxThatAreNotOnTheList(String expression) {
		assertRefused("SELECT " + expression + " AS x FROM links l WHERE l.user_id = :user_id");
		assertRefused(LINKS + " AND " + expression + " IS NOT NULL");
	}

	@ParameterizedTest
	@ValueSource(strings = {
			// no real filter
			"SELECT 1", "SELECT l.short_code FROM links l", "SELECT l.short_code FROM links l WHERE l.user_id = 1",
			"SELECT l.short_code FROM links l WHERE l.id = :user_id", "SELECT l.short_code FROM links l WHERE l.user_id = :other",
			"SELECT l.short_code FROM links l WHERE l.user_id >= :user_id", "SELECT l.short_code FROM links l WHERE l.user_id = l.user_id",
			"SELECT 'l.user_id = :user_id' AS x FROM links l",
			// a filter that is cancelled
			LINKS + " OR true", "SELECT l.short_code FROM links l WHERE NOT l.user_id = :user_id",
			"SELECT l.short_code FROM links l WHERE NOT (l.user_id = :user_id)", "SELECT l.short_code FROM links l WHERE (l.user_id = :user_id) IS NOT NULL",
			"SELECT l.short_code FROM links l WHERE l.user_id = :user_id IS NOT NULL",
			"SELECT l.short_code FROM links l WHERE CASE WHEN l.user_id = :user_id THEN true ELSE true END",
			"SELECT l.user_id = :user_id AS mine, l.short_code FROM links l", "SELECT max(l.id) FROM links l HAVING max(l.user_id) = :user_id",
			// one part has it, another does not
			LINKS + " UNION SELECT short_code FROM links", LINKS + " AND EXISTS (SELECT 1 FROM links x WHERE x.short_code LIKE 'a%')",
			"SELECT x.short_code FROM links l JOIN links x ON x.id > l.id WHERE l.user_id = :user_id",
			"SELECT x.short_code FROM (SELECT short_code FROM links) x JOIN links l ON l.user_id = :user_id",
			"WITH a AS (SELECT short_code FROM links) SELECT a.short_code FROM a, links l WHERE l.user_id = :user_id",
			// a renamed column poses as user_id
			"SELECT l.short_code FROM links l(user_id, id, short_code) WHERE l.user_id = :user_id",
			// ON of an outer join does not remove rows
			"SELECT l.short_code FROM links l LEFT JOIN click_events c ON c.link_id = l.id AND l.user_id = :user_id",
			"SELECT l.short_code FROM click_events c RIGHT JOIN links l ON l.id = c.link_id AND l.user_id = :user_id",
			// clicks that are not tied to an own link
			"SELECT count(*) FROM click_events", "SELECT count(*) FROM click_events c, links l WHERE l.user_id = :user_id",
			"SELECT count(*) FROM click_events c JOIN links l ON l.id <> c.link_id WHERE l.user_id = :user_id",
			"SELECT count(*) FROM click_events c JOIN links l ON l.id = c.id WHERE l.user_id = :user_id",
			"SELECT count(*) FROM click_events c JOIN links l ON l.id = c.link_id OR true WHERE l.user_id = :user_id",
			"SELECT a.referrer FROM click_events a, click_events b, links l WHERE a.link_id = b.link_id AND l.user_id = :user_id",
			"SELECT c.referrer FROM links l CROSS JOIN click_events c LEFT JOIN click_events d ON c.link_id = l.id AND d.link_id = l.id WHERE l.user_id = :user_id",
			"SELECT c.referrer FROM click_events c LEFT JOIN (SELECT id FROM links WHERE user_id = :user_id) m ON m.id = c.link_id",
			"SELECT c.referrer FROM click_events c WHERE c.link_id NOT IN (SELECT id FROM links WHERE user_id = :user_id)",
			"SELECT c.referrer FROM click_events c WHERE c.link_id IN (SELECT user_id FROM links WHERE user_id = :user_id)",
			"SELECT c.referrer FROM click_events c JOIN (SELECT id + 1 AS id FROM links WHERE user_id = :user_id) m ON m.id = c.link_id",
			"SELECT c.referrer FROM click_events c JOIN (SELECT id FROM links WHERE user_id = :user_id UNION SELECT user_id FROM links WHERE user_id = :user_id) m ON m.id = c.link_id",
	})
	void refusesQueriesThatCouldReturnOtherUsersData(String sql) {
		assertRefused(sql);
	}

	@Test
	void keepsConditionsApart() {
		assertThat(guard.check(CLICKS + " AND (c.country = 'IN' OR c.country IS NULL)"))
			.endsWith("WHERE l.user_id = :user_id AND (c.country = 'IN' OR c.country IS NULL) LIMIT 100");
	}

	@Test
	void addsOrLowersTheRowLimit() {
		assertThat(guard.check(LINKS)).endsWith(" LIMIT 100");
		assertThat(guard.check(LINKS + " LIMIT 5")).endsWith(" LIMIT 5");
		assertThat(guard.check(LINKS + " LIMIT 5 OFFSET 10")).endsWith(" LIMIT 5 OFFSET 10");
		assertThat(guard.check(LINKS + " LIMIT 1000000")).endsWith(" LIMIT 100");
		assertThat(guard.check(LINKS + " LIMIT 99999999999999999999999")).endsWith(" LIMIT 100");
		assertThat(guard.check(LINKS + " UNION " + LINKS)).endsWith(" LIMIT 100");
		assertRefused(LINKS + " LIMIT ALL");
		assertRefused(LINKS + " LIMIT (SELECT count(*) FROM users)");
		assertRefused(LINKS + " FETCH FIRST 1000 ROWS ONLY");
	}

	@Test
	@Timeout(3)
	void hugeOrDeeplyNestedInputIsRefusedQuickly() {
		assertRefused(LINKS + " AND 1 = " + "(".repeat(2000) + "1" + ")".repeat(2000));
		assertRefused(LINKS + " AND l.id IN (" + "1,".repeat(5000) + "1)");
	}
}
