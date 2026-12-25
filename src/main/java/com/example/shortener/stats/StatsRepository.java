package com.example.shortener.stats;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class StatsRepository {

	private final JdbcClient jdbc;

	StatsRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Finished days come from the small rollup table; today is counted live so it is never behind. */
	Map<LocalDate, Long> clicksPerDay(long linkId, LocalDate from, LocalDate today) {
		return jdbc.sql("""
				SELECT day, click_count FROM daily_link_stats
				WHERE link_id = :linkId AND day >= :from AND day < :today
				UNION ALL
				SELECT :today, count(*) FROM click_events
				WHERE link_id = :linkId AND clicked_at >= :todayStart
				""")
			.param("linkId", linkId)
			.param("from", from)
			.param("today", today)
			.param("todayStart", startOf(today))
			.query((row, n) -> Map.entry(row.getObject(1, LocalDate.class), row.getLong(2)))
			.list() // not stream(): that keeps the connection until the stream is closed
			.stream()
			.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

	List<ReferrerCount> topReferrers(long linkId, LocalDate from, int limit) {
		return jdbc.sql("""
				SELECT referrer, count(*) AS clicks FROM click_events
				WHERE link_id = :linkId AND clicked_at >= :from
				GROUP BY referrer
				ORDER BY clicks DESC, referrer
				LIMIT :limit
				""")
			.param("linkId", linkId)
			.param("from", startOf(from))
			.param("limit", limit)
			.query((row, n) -> new ReferrerCount(row.getString(1), row.getLong(2)))
			.list();
	}

	private static OffsetDateTime startOf(LocalDate day) {
		return day.atStartOfDay().atOffset(ZoneOffset.UTC);
	}

	/** A null referrer means the visitor came directly, or the browser did not say. */
	record ReferrerCount(String referrer, long clicks) {
	}
}
