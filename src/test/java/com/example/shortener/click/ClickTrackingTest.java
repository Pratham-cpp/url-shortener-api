package com.example.shortener.click;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;

import java.sql.Date;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import com.example.shortener.IntegrationTest;
import com.example.shortener.TestLinks;
import com.example.shortener.TestLinks.Created;
import com.example.shortener.TestUsers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class ClickTrackingTest {

	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	DailyStatsJob job;
	@Autowired
	ClickRepository repository;

	Created link;

	@BeforeEach
	void createLink() throws Exception {
		link = TestLinks.create(mvc, TestUsers.signup(mvc));
	}

	private int savedClicks() {
		return jdbc.queryForObject("SELECT count(*) FROM click_events WHERE link_id = ?", Integer.class, link.id());
	}

	private long dailyCount(LocalDate day) {
		return jdbc.queryForObject("SELECT coalesce(sum(click_count), 0) FROM daily_link_stats WHERE link_id = ? AND day = ?",
				Long.class, link.id(), Date.valueOf(day));
	}

	private void insertClick(Instant at) {
		repository.insertAll(List.of(ClickEvent.of(link.id(), at, null, null, null)));
	}

	@Test
	void redirectIsRecordedInTheBackground() throws Exception {
		mvc.perform(get("/" + link.shortCode()).header("Referer", "https://news.example/post?id=1")
			.header("User-Agent", "TestBrowser/1.0").header("CF-IPCountry", "IN"));
		mvc.perform(head("/" + link.shortCode())); // not a click
		await().atMost(Duration.ofSeconds(5)).until(() -> savedClicks() == 1);
		Map<String, Object> row = jdbc.queryForMap("SELECT * FROM click_events WHERE link_id = ?", link.id());
		assertThat(row).containsEntry("referrer", "news.example").containsEntry("user_agent", "TestBrowser/1.0")
			.containsEntry("country", "IN");
	}

	@Test
	void jobCountsPerUtcDayAndCanRunAgain() {
		Instant midnight = Instant.now().truncatedTo(ChronoUnit.DAYS);
		LocalDate today = LocalDate.ofInstant(midnight, ZoneOffset.UTC);
		insertClick(midnight.minusSeconds(1));
		insertClick(midnight);
		job.run();
		job.run();
		assertThat(dailyCount(today.minusDays(1))).isEqualTo(1);
		assertThat(dailyCount(today)).isEqualTo(1);

		insertClick(midnight.plusMillis(1));
		job.run();
		assertThat(dailyCount(today)).isEqualTo(2);
	}
}
