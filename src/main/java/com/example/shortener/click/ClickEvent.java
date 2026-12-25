package com.example.shortener.click;

import java.net.URI;
import java.time.Instant;
import java.util.Locale;

/** One click, already cleaned up. Anything missing or malformed is null. Never contains an IP address. */
public record ClickEvent(long linkId, Instant clickedAt, String country, String referrer, String userAgent) {

	public static ClickEvent of(long linkId, Instant clickedAt, String country, String referrer, String userAgent) {
		return new ClickEvent(linkId, clickedAt, cleanCountry(country), hostOf(referrer), truncate(userAgent, 512));
	}

	private static String cleanCountry(String country) {
		// Cloudflare sends XX for "unknown".
		return country != null && country.matches("[A-Z]{2}") && !country.equals("XX") ? country : null;
	}

	/** Keeps only the host. Full referrer URLs can contain search terms or session tokens. */
	private static String hostOf(String referrer) {
		if (referrer == null) {
			return null;
		}
		try {
			String host = URI.create(referrer).getHost();
			return host == null ? null : truncate(host.toLowerCase(Locale.ROOT), 255);
		}
		catch (IllegalArgumentException e) {
			return null;
		}
	}

	private static String truncate(String text, int max) {
		return text == null || text.length() <= max ? text : text.substring(0, max);
	}
}
