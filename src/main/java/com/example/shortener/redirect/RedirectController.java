package com.example.shortener.redirect;

import java.net.URI;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RedirectController {

	private final RedirectService redirects;

	RedirectController(RedirectService redirects) {
		this.redirects = redirects;
	}

	/**
	 * 302 and no-store, not 301: browsers remember a 301 forever, which would hide later clicks
	 * and keep a deactivated link working.
	 */
	@GetMapping("/{shortCode:[A-Za-z0-9_-]{3,32}}")
	ResponseEntity<Void> redirect(@PathVariable String shortCode) {
		CachedLink link = redirects.resolve(shortCode);
		return ResponseEntity.status(HttpStatus.FOUND)
			.location(URI.create(link.url()))
			.cacheControl(CacheControl.noStore())
			.build();
	}
}
