package com.example.shortener.redirect;

import java.net.URI;
import java.time.Clock;

import com.example.shortener.click.ClickEvent;
import com.example.shortener.click.ClickRecorder;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RedirectController {

	private final RedirectService redirects;
	private final ClickRecorder clicks;
	private final Clock clock;

	RedirectController(RedirectService redirects, ClickRecorder clicks, Clock clock) {
		this.redirects = redirects;
		this.clicks = clicks;
		this.clock = clock;
	}

	/**
	 * 302 and no-store, not 301: browsers remember a 301 forever, which would hide later clicks
	 * and keep a deactivated link working.
	 */
	@GetMapping("/{shortCode:[A-Za-z0-9_-]{3,32}}")
	ResponseEntity<Void> redirect(@PathVariable String shortCode, HttpServletRequest request) {
		CachedLink link = redirects.resolve(shortCode);
		if ("GET".equals(request.getMethod())) { // Spring also routes HEAD here; a preview is not a click
			// CF-IPCountry is set by Cloudflare when it is in front of the server, otherwise absent.
			clicks.record(ClickEvent.of(link.linkId(), clock.instant(), request.getHeader("CF-IPCountry"),
					request.getHeader(HttpHeaders.REFERER), request.getHeader(HttpHeaders.USER_AGENT)));
		}
		return ResponseEntity.status(HttpStatus.FOUND)
			.location(URI.create(link.url()))
			.cacheControl(CacheControl.noStore())
			.build();
	}
}
