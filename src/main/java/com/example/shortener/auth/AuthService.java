package com.example.shortener.auth;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;

import com.example.shortener.common.ApiException;
import com.example.shortener.user.User;
import com.example.shortener.user.UserRepository;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

	private static final int BCRYPT_MAX_BYTES = 72;

	private final UserRepository users;
	private final PasswordEncoder passwords;
	private final Clock clock;
	private final String dummyHash;

	AuthService(UserRepository users, PasswordEncoder passwords, Clock clock) {
		this.users = users;
		this.passwords = passwords;
		this.clock = clock;
		this.dummyHash = passwords.encode("no user has this password");
	}

	/** Returns the new user's id. */
	public long signup(String email, String password) {
		if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
			// BCrypt ignores everything after 72 bytes, so refuse instead of truncating.
			throw new ApiException(HttpStatus.BAD_REQUEST, "password_too_long", "Password must be at most 72 bytes");
		}
		try {
			// The unique constraint decides, so two simultaneous signups cannot both win.
			return users.saveAndFlush(new User(normalise(email), passwords.encode(password), clock.instant())).getId();
		}
		catch (DataIntegrityViolationException e) {
			throw new ApiException(HttpStatus.CONFLICT, "email_taken", "An account with this email already exists");
		}
	}

	/** Returns the user's id, or fails with the same error for an unknown email and a wrong password. */
	public long login(String email, String password) {
		Optional<User> user = users.findByEmail(normalise(email));
		// Always do one BCrypt check, so response time does not reveal which emails exist.
		boolean matches = passwords.matches(password, user.map(User::getPasswordHash).orElse(dummyHash));
		if (user.isEmpty() || !matches) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "invalid_credentials", "Email or password is incorrect");
		}
		return user.get().getId();
	}

	private static String normalise(String email) {
		return email.trim().toLowerCase(Locale.ROOT);
	}
}
