package com.example.shortener.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import com.example.shortener.common.ApiException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Long-lived random tokens that can be swapped for a new access token. Each works once and is
 * replaced on use. If an old one shows up again, someone copied it, so the whole login is ended.
 */
@Service
public class RefreshTokenService {

	/** Two browser tabs can send the same token at nearly the same moment. That is not theft. */
	private static final Duration REUSE_GRACE = Duration.ofSeconds(10);

	private final SecureRandom random = new SecureRandom();
	private final JdbcClient jdbc;
	private final Clock clock;
	private final Duration ttl;

	RefreshTokenService(JdbcClient jdbc, Clock clock, @Value("${app.jwt.refresh-token-ttl}") Duration ttl) {
		this.jdbc = jdbc;
		this.clock = clock;
		this.ttl = ttl;
	}

	public String issue(long userId) {
		return issue(userId, UUID.randomUUID());
	}

	private String issue(long userId, UUID family) {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		Instant now = clock.instant();
		jdbc.sql("INSERT INTO refresh_tokens (user_id, family_id, token_hash, created_at, expires_at) VALUES (?, ?, ?, ?, ?)")
			.params(userId, family, hash(token), Timestamp.from(now), Timestamp.from(now.plus(ttl)))
			.update();
		return token;
	}

	/** noRollbackFor: ending a stolen login must be saved even though the request itself fails. */
	@Transactional(noRollbackFor = ApiException.class)
	public Rotated rotate(String token) {
		Timestamp now = Timestamp.from(clock.instant());
		// One atomic statement marks the token as used, so two requests cannot both succeed.
		return jdbc.sql("""
				UPDATE refresh_tokens SET used_at = :now
				WHERE token_hash = :hash AND used_at IS NULL AND expires_at > :now
				RETURNING user_id, family_id
				""")
			.param("now", now)
			.param("hash", hash(token))
			.query((row, n) -> new Family(row.getLong(1), row.getObject(2, UUID.class)))
			.optional()
			.map(family -> new Rotated(family.userId(), issue(family.userId(), family.id())))
			.orElseThrow(() -> {
				endLoginIfReused(token);
				return new ApiException(HttpStatus.UNAUTHORIZED, "invalid_refresh_token", "Please log in again");
			});
	}

	private void endLoginIfReused(String token) {
		jdbc.sql("""
				UPDATE refresh_tokens SET used_at = :now
				WHERE used_at IS NULL AND family_id =
				      (SELECT family_id FROM refresh_tokens WHERE token_hash = :hash AND used_at < :graceStart)
				""")
			.param("now", Timestamp.from(clock.instant()))
			.param("hash", hash(token))
			.param("graceStart", Timestamp.from(clock.instant().minus(REUSE_GRACE)))
			.update();
	}

	/** Logout: no token of this login works any more. */
	public void revoke(String token) {
		jdbc.sql("""
				UPDATE refresh_tokens SET used_at = :now
				WHERE used_at IS NULL AND family_id = (SELECT family_id FROM refresh_tokens WHERE token_hash = :hash)
				""")
			.param("now", Timestamp.from(clock.instant()))
			.param("hash", hash(token))
			.update();
	}

	@Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT24H")
	void deleteExpired() {
		jdbc.sql("DELETE FROM refresh_tokens WHERE expires_at < ?").param(Timestamp.from(clock.instant())).update();
	}

	/** Plain SHA-256 is enough here: the token is 256 random bits, so it cannot be guessed like a password. */
	private static String hash(String token) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	public record Rotated(long userId, String token) {
	}

	private record Family(long userId, UUID id) {
	}
}
