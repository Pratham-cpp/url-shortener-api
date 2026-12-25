package com.example.shortener.redirect;

import java.time.Clock;

import com.example.shortener.common.ApiException;
import com.example.shortener.link.Link;
import com.example.shortener.link.LinkRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class RedirectService {

	private final LinkRepository links;
	private final LinkCache cache;
	private final Clock clock;

	RedirectService(LinkRepository links, LinkCache cache, Clock clock) {
		this.links = links;
		this.cache = cache;
		this.clock = clock;
	}

	/** Cache first, then the database. 404 if the code never existed, 410 if it no longer works. */
	public CachedLink resolve(String shortCode) {
		CachedLink cached = cache.get(shortCode).orElse(null);
		if (cached != null && !cached.isExpired(clock.instant())) {
			return cached;
		}
		Link link = links.findByShortCode(shortCode)
			.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "link_not_found", "This short link does not exist"));
		CachedLink fresh = CachedLink.of(link);
		if (!link.isActive() || fresh.isExpired(clock.instant())) {
			throw new ApiException(HttpStatus.GONE, "link_gone", "This short link has expired or was deactivated");
		}
		cache.put(shortCode, fresh);
		return fresh;
	}
}
