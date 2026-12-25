package com.example.shortener.click;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Adds up click_events per link and day into daily_link_stats. */
@Component
public class DailyStatsJob {

	private static final Logger log = LoggerFactory.getLogger(DailyStatsJob.class);

	private final JdbcTemplate jdbc;

	DailyStatsJob(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Recounts from the day before the last one it has, and overwrites. Running it twice, or on two
	 * servers at once, gives the same numbers; after a long pause it catches up by itself.
	 */
	@Scheduled(initialDelayString = "PT5S", fixedDelayString = "${app.daily-stats-interval}")
	public void run() {
		int rows = jdbc.update("""
				INSERT INTO daily_link_stats (link_id, day, click_count)
				SELECT link_id, (clicked_at AT TIME ZONE 'UTC')::date AS day, count(*)
				FROM click_events
				WHERE clicked_at >= (SELECT coalesce(max(day) - 1, DATE '2000-01-01') FROM daily_link_stats)::timestamp AT TIME ZONE 'UTC'
				GROUP BY 1, 2
				ORDER BY 1, 2   -- same lock order everywhere, so two servers cannot deadlock
				ON CONFLICT (link_id, day) DO UPDATE SET click_count = EXCLUDED.click_count
				WHERE daily_link_stats.click_count <> EXCLUDED.click_count
				""");
		log.debug("Daily stats: {} rows changed", rows);
	}
}
