package com.example.shortener.config;

import java.time.Duration;
import java.util.List;

import com.example.shortener.common.ApiExceptionHandler;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import tools.jackson.databind.json.JsonMapper;

@Configuration
public class SecurityConfig {

	/** Everything is closed by default; public paths are listed one by one. */
	@Bean
	SecurityFilterChain api(HttpSecurity http, JsonMapper json) throws Exception {
		return http
			.authorizeHttpRequests(auth -> auth
				.requestMatchers("/actuator/health/**").permitAll()
				.requestMatchers(HttpMethod.POST, "/api/v1/auth/signup", "/api/v1/auth/login",
						"/api/v1/auth/refresh", "/api/v1/auth/logout").permitAll()
				.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
				.requestMatchers("/error").permitAll()
				.requestMatchers(HttpMethod.GET, "/{shortCode:[A-Za-z0-9_-]{3,32}}").permitAll() // redirects
				.anyRequest().authenticated())
			.oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults())
				.authenticationEntryPoint(unauthorized(json)))
			.exceptionHandling(e -> e.authenticationEntryPoint(unauthorized(json)))
			.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			// CSRF protects requests a browser authenticates by itself. Here that is only the refresh
			// cookie, and CORS refuses those requests from any origin except the UI.
			.csrf(csrf -> csrf.disable())
			.cors(Customizer.withDefaults())
			.formLogin(form -> form.disable())
			.httpBasic(basic -> basic.disable())
			.logout(logout -> logout.disable())
			.build();
	}

	/** Security errors happen before any controller, so they need their own way to the common format. */
	private static AuthenticationEntryPoint unauthorized(JsonMapper json) {
		AuthenticationEntryPoint bearer = new BearerTokenAuthenticationEntryPoint();
		return (request, response, e) -> {
			bearer.commence(request, response, e); // sets 401 and WWW-Authenticate
			response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
			json.writeValue(response.getOutputStream(),
					ApiExceptionHandler.problem(HttpStatus.UNAUTHORIZED, "unauthorized", "A valid access token is required"));
		};
	}

	/** Only the UI's own origin may call the API from a browser. */
	@Bean
	CorsConfigurationSource corsConfigurationSource(@Value("${app.ui-origin}") String uiOrigin) {
		CorsConfiguration cors = new CorsConfiguration();
		cors.setAllowedOrigins(List.of(uiOrigin));
		cors.setAllowedMethods(List.of("GET", "POST", "DELETE"));
		cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
		cors.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER, "X-Request-Id"));
		cors.setAllowCredentials(true); // for the refresh cookie
		cors.setMaxAge(Duration.ofHours(1));
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/api/v1/**", cors);
		return source;
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}
}
