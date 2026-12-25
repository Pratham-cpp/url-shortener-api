package com.example.shortener.auth;

import java.time.Clock;
import java.time.Instant;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** Issues signed access tokens. The subject is the user id; nothing private goes inside. */
@Service
public class TokenService {

	static final String ISSUER = "url-shortener-api";

	private final JwtEncoder encoder;
	private final JwtProperties props;
	private final Clock clock;

	TokenService(JwtEncoder encoder, JwtProperties props, Clock clock) {
		this.encoder = encoder;
		this.props = props;
		this.clock = clock;
	}

	public AccessToken issue(long userId) {
		return issue(userId, clock.instant());
	}

	/** Separate so a test can issue a token in the past. */
	AccessToken issue(long userId, Instant issuedAt) {
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(ISSUER)
			.subject(Long.toString(userId))
			.issuedAt(issuedAt)
			.expiresAt(issuedAt.plus(props.accessTokenTtl()))
			.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
		return new AccessToken(token, "Bearer", props.accessTokenTtl().toSeconds());
	}

	public record AccessToken(String accessToken, String tokenType, long expiresIn) {
	}
}
