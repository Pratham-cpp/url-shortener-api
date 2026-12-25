package com.example.shortener.link;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;

import com.example.shortener.common.ApiException;
import com.example.shortener.redirect.LinkCache;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class LinkService {

	static final int MAX_PAGE_SIZE = 50;

	/** First path segments the application itself uses, so they can never be short codes. */
	private static final Set<String> RESERVED = Set.of("api", "actuator", "error", "docs", "v3", "swagger-ui");

	private final LinkRepository links;
	private final UrlValidator urls;
	private final LinkCache cache;
	private final Clock clock;

	LinkService(LinkRepository links, UrlValidator urls, LinkCache cache, Clock clock) {
		this.links = links;
		this.urls = urls;
		this.cache = cache;
		this.clock = clock;
	}

	public Link create(long userId, String url, String alias, Instant expiresAt) {
		urls.validate(url);
		Instant now = clock.instant();
		if (expiresAt != null && !expiresAt.isAfter(now)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "invalid_expiry", "The expiry must be in the future");
		}
		if (alias == null) {
			return links.saveAndFlush(new Link(userId, generateCode(), url, now, expiresAt));
		}
		if (isReserved(alias)) {
			throw aliasTaken();
		}
		try {
			// No "does it exist?" query first: two requests could both see "no". The constraint decides.
			return links.saveAndFlush(new Link(userId, alias, url, now, expiresAt));
		}
		catch (DataIntegrityViolationException e) {
			throw aliasTaken();
		}
	}

	/**
	 * Two generated codes can never be equal, because the sequence never repeats a number. The only
	 * thing a new code can meet is a custom alias someone already chose, and then we take the next one.
	 */
	private String generateCode() {
		String code;
		do {
			code = Base62.encode(links.nextCodeNumber());
		}
		while (isReserved(code) || links.existsByShortCode(code));
		return code;
	}

	public Page<Link> list(long userId, int page, int size) {
		return links.findByUserIdOrderByIdDesc(userId, PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE)));
	}

	/** Another user's link gives the same 404 as a missing one, so ids reveal nothing. */
	public Link getOwned(long userId, long linkId) {
		return links.findByIdAndUserId(linkId, userId)
			.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "link_not_found", "Link not found"));
	}

	public void deactivate(long userId, long linkId) {
		Link link = getOwned(userId, linkId);
		link.deactivate();
		links.save(link);                    // commits first ...
		cache.evict(link.getShortCode());    // ... so a new read cannot put the old state back
	}

	private static boolean isReserved(String code) {
		return RESERVED.contains(code.toLowerCase(Locale.ROOT));
	}

	private static ApiException aliasTaken() {
		return new ApiException(HttpStatus.CONFLICT, "alias_taken", "This alias is already taken");
	}
}
