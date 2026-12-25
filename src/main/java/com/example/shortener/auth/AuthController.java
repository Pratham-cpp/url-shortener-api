package com.example.shortener.auth;

import java.time.Duration;

import com.example.shortener.auth.RefreshTokenService.Rotated;
import com.example.shortener.auth.TokenService.AccessToken;
import com.example.shortener.common.ApiException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The short-lived access token goes into the response body and the page keeps it in memory. The
 * refresh token goes into an HttpOnly cookie, which scripts on the page cannot read.
 */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

	private static final String COOKIE = "refresh_token";

	private final AuthService auth;
	private final TokenService tokens;
	private final RefreshTokenService refreshTokens;
	private final Duration refreshTtl;
	private final boolean cookieSecure;
	private final String cookieSameSite;

	AuthController(AuthService auth, TokenService tokens, RefreshTokenService refreshTokens,
			@Value("${app.jwt.refresh-token-ttl}") Duration refreshTtl,
			@Value("${app.refresh-cookie.secure}") boolean cookieSecure,
			@Value("${app.refresh-cookie.same-site}") String cookieSameSite) {
		this.auth = auth;
		this.tokens = tokens;
		this.refreshTokens = refreshTokens;
		this.refreshTtl = refreshTtl;
		this.cookieSecure = cookieSecure;
		this.cookieSameSite = cookieSameSite;
	}

	@PostMapping("/signup")
	ResponseEntity<AccessToken> signup(@Valid @RequestBody SignupRequest request) {
		long userId = auth.signup(request.email(), request.password());
		return loggedIn(HttpStatus.CREATED, userId, refreshTokens.issue(userId));
	}

	@PostMapping("/login")
	ResponseEntity<AccessToken> login(@Valid @RequestBody LoginRequest request) {
		long userId = auth.login(request.email(), request.password());
		return loggedIn(HttpStatus.OK, userId, refreshTokens.issue(userId));
	}

	/**
	 * Uses a cookie, so another website could make the browser send this request. The CORS filter
	 * stops that: it refuses any request whose Origin is not the UI.
	 */
	@PostMapping("/refresh")
	ResponseEntity<AccessToken> refresh(@CookieValue(name = COOKIE, required = false) String token) {
		if (token == null) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "invalid_refresh_token", "Please log in again");
		}
		Rotated rotated = refreshTokens.rotate(token);
		return loggedIn(HttpStatus.OK, rotated.userId(), rotated.token());
	}

	@PostMapping("/logout")
	ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String token) {
		if (token != null) {
			refreshTokens.revoke(token);
		}
		return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
	}

	private ResponseEntity<AccessToken> loggedIn(HttpStatus status, long userId, String refreshToken) {
		return ResponseEntity.status(status)
			.header(HttpHeaders.SET_COOKIE, cookie(refreshToken, refreshTtl))
			.header(HttpHeaders.CACHE_CONTROL, "no-store")
			.body(tokens.issue(userId));
	}

	private String cookie(String value, Duration maxAge) {
		return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(cookieSecure).sameSite(cookieSameSite)
			.path("/api/v1/auth").maxAge(maxAge).build().toString();
	}

	record SignupRequest(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(min = 8, max = 72) String password) {

		@Override
		public String toString() {
			return "SignupRequest[email and password hidden]"; // never let a password reach a log
		}
	}

	record LoginRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 200) String password) {

		@Override
		public String toString() {
			return "LoginRequest[email and password hidden]";
		}
	}
}
