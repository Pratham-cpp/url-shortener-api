package com.example.shortener.ratelimit;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Finds the caller's address and turns it into a keyed hash, so no raw IP address is ever stored. */
@Component
public class ClientIp {

	private final int trustedProxies;
	private final SecretKeySpec key;

	ClientIp(RateLimitProperties props, @Value("${app.jwt.secret}") String secret) {
		this.trustedProxies = props.trustedProxies();
		this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
	}

	/** A plain hash of an IPv4 address can be reversed by trying all of them; one with a secret key cannot. */
	public String hashed(HttpServletRequest request) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(key);
			byte[] hash = mac.doFinal(("client-ip:" + address(request)).getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash, 0, 16);
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Each proxy appends the address it saw to X-Forwarded-For. Callers can send their own fake
	 * entries, but those end up on the left. So count from the right, past only our own proxies.
	 */
	String address(HttpServletRequest request) {
		String forwarded = request.getHeader("X-Forwarded-For");
		if (trustedProxies == 0 || forwarded == null) {
			return request.getRemoteAddr();
		}
		String[] hops = forwarded.split(",");
		return hops[Math.max(0, hops.length - trustedProxies)].trim();
	}
}
