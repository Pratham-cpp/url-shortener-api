package com.example.shortener.click;

import java.sql.Timestamp;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Plain JDBC, because JPA would insert the rows one by one and track every object for nothing. */
@Repository
class ClickRepository {

	private final JdbcTemplate jdbc;

	ClickRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** All or nothing, so a failed batch can be retried without counting clicks twice. */
	@Transactional
	public void insertAll(List<ClickEvent> clicks) {
		jdbc.batchUpdate("INSERT INTO click_events (link_id, clicked_at, country, referrer, user_agent) VALUES (?, ?, ?, ?, ?)",
				clicks, clicks.size(), (statement, click) -> {
					statement.setLong(1, click.linkId());
					statement.setTimestamp(2, Timestamp.from(click.clickedAt()));
					statement.setString(3, click.country());
					statement.setString(4, click.referrer());
					statement.setString(5, click.userAgent());
				});
	}
}
