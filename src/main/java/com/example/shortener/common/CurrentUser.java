package com.example.shortener.common;

import org.springframework.security.oauth2.jwt.Jwt;

/** The user id always comes from the verified token, never from request input. */
public final class CurrentUser {

	private CurrentUser() {
	}

	public static long id(Jwt jwt) {
		return Long.parseLong(jwt.getSubject());
	}
}
