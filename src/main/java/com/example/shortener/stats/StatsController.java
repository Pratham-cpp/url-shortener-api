package com.example.shortener.stats;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.example.shortener.common.CurrentUser;
import com.example.shortener.link.Link;
import com.example.shortener.link.LinkService;
import com.example.shortener.stats.StatsRepository.ReferrerCount;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class StatsController {

	private static final int TOP_REFERRERS = 10;

	private final LinkService links;
	private final StatsRepository stats;
	private final Clock clock;

	StatsController(LinkService links, StatsRepository stats, Clock clock) {
		this.links = links;
		this.stats = stats;
		this.clock = clock;
	}

	/** All days are UTC days. Days without clicks are included as zero, so a chart has no gaps. */
	@GetMapping("/api/v1/links/{id}/stats")
	LinkStats stats(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
			@RequestParam(defaultValue = "30") @Min(1) @Max(90) int days) {
		Link link = links.getOwned(CurrentUser.id(jwt), id); // 404 unless this user owns the link
		LocalDate today = LocalDate.now(clock);
		LocalDate from = today.minusDays(days - 1L);
		Map<LocalDate, Long> counts = stats.clicksPerDay(id, from, today);
		List<DayCount> perDay = from.datesUntil(today.plusDays(1))
			.map(day -> new DayCount(day, counts.getOrDefault(day, 0L)))
			.toList();
		long total = perDay.stream().mapToLong(DayCount::clicks).sum();
		return new LinkStats(id, link.getShortCode(), link.getOriginalUrl(), days, total, perDay, stats.topReferrers(id, from, TOP_REFERRERS));
	}

	record DayCount(LocalDate day, long clicks) {
	}

	record LinkStats(long linkId, String shortCode, String originalUrl, int days, long totalClicks,
			List<DayCount> clicksPerDay, List<ReferrerCount> topReferrers) {
	}
}
