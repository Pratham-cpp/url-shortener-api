package com.example.shortener.stats;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.example.shortener.IntegrationTest;
import com.example.shortener.TestLinks;
import com.example.shortener.TestUsers;
import com.example.shortener.click.DailyStatsJob;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class StatsApiTest {

	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	DailyStatsJob job;

	String bearer;
	int linkId;

	@BeforeEach
	void createLink() throws Exception {
		bearer = TestUsers.signup(mvc);
		linkId = TestLinks.create(mvc, bearer).id();
	}

	private void clicks(int count, Instant at, String referrer) {
		for (int i = 0; i < count; i++) {
			jdbc.update("INSERT INTO click_events (link_id, clicked_at, referrer) VALUES (?, ?, ?)", linkId, Timestamp.from(at), referrer);
		}
	}

	@Test
	void combinesFinishedDaysWithLiveCountForToday() throws Exception {
		Instant midnight = Instant.now().truncatedTo(ChronoUnit.DAYS);
		clicks(3, midnight.minus(1, ChronoUnit.HOURS), "news.example");
		job.run();
		clicks(2, midnight, null); // after the job ran, so only the live count can see these
		mvc.perform(get("/api/v1/links/" + linkId + "/stats?days=7").header("Authorization", bearer))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.originalUrl").value("https://example.com"))
			.andExpect(jsonPath("$.totalClicks").value(5))
			.andExpect(jsonPath("$.clicksPerDay", hasSize(7)))
			.andExpect(jsonPath("$.clicksPerDay[6].clicks").value(2))
			.andExpect(jsonPath("$.clicksPerDay[5].clicks").value(3))
			.andExpect(jsonPath("$.clicksPerDay[0].clicks").value(0))
			.andExpect(jsonPath("$.topReferrers[0].referrer").value("news.example"))
			.andExpect(jsonPath("$.topReferrers[0].clicks").value(3))
			.andExpect(jsonPath("$.topReferrers[1].referrer").isEmpty());
	}

	@Test
	void clicksOutsideTheWindowAreNotCounted() throws Exception {
		clicks(4, Instant.now().minus(10, ChronoUnit.DAYS), "old.example");
		mvc.perform(get("/api/v1/links/" + linkId + "/stats?days=7").header("Authorization", bearer))
			.andExpect(jsonPath("$.totalClicks").value(0)).andExpect(jsonPath("$.topReferrers", hasSize(0)));
	}

	/** A query that does not give its connection back only shows once the pool (10 connections) is empty. */
	@Test
	void connectionsAreReturnedToThePool() throws Exception {
		for (int i = 0; i < 15; i++) {
			mvc.perform(get("/api/v1/links/" + linkId + "/stats").header("Authorization", bearer)).andExpect(status().isOk());
		}
	}

	@Test
	void onlyTheOwnerCanSeeStats() throws Exception {
		mvc.perform(get("/api/v1/links/" + linkId + "/stats").header("Authorization", TestUsers.signup(mvc)))
			.andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/links/" + linkId + "/stats")).andExpect(status().isUnauthorized());
	}

	@Test
	void windowIsLimited() throws Exception {
		mvc.perform(get("/api/v1/links/" + linkId + "/stats?days=91").header("Authorization", bearer)).andExpect(status().isBadRequest());
	}
}
