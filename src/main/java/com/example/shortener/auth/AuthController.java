package com.example.shortener.auth;

import com.example.shortener.auth.TokenService.AccessToken;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

	private final AuthService auth;
	private final TokenService tokens;

	AuthController(AuthService auth, TokenService tokens) {
		this.auth = auth;
		this.tokens = tokens;
	}

	@PostMapping("/signup")
	@ResponseStatus(HttpStatus.CREATED)
	AccessToken signup(@Valid @RequestBody SignupRequest request) {
		return tokens.issue(auth.signup(request.email(), request.password()));
	}

	@PostMapping("/login")
	AccessToken login(@Valid @RequestBody LoginRequest request) {
		return tokens.issue(auth.login(request.email(), request.password()));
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
