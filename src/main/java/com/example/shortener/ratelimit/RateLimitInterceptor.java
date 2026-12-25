package com.example.shortener.ratelimit;

import com.example.shortener.ratelimit.RateLimitProperties.Policy;
import com.example.shortener.ratelimit.RateLimiter.Decision;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** Decides which limit applies to a request and asks the {@link RateLimiter}. */
@Component
class RateLimitInterceptor implements HandlerInterceptor {

	private static final Logger log = LoggerFactory.getLogger(RateLimitInterceptor.class);

	private final RateLimiter limiter;
	private final RateLimitProperties limits;
	private final ClientIp clientIp;

	RateLimitInterceptor(RateLimiter limiter, RateLimitProperties limits, ClientIp clientIp) {
		this.limiter = limiter;
		this.limits = limits;
		this.clientIp = clientIp;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		String path = request.getRequestURI();
		boolean post = "POST".equals(request.getMethod());
		if (post && path.equals("/api/v1/auth/login")) {
			check("login:" + clientIp.hashed(request), limits.login());
		}
		else if (post && path.equals("/api/v1/links")) {
			// Runs after Spring Security, so the user is known. The name is the user id.
			check("create-link:" + request.getUserPrincipal().getName(), limits.createLink());
		}
		else if (!post && path.indexOf('/', 1) < 0) {
			check("redirect:" + clientIp.hashed(request), limits.redirect());
		}
		return true;
	}

	private void check(String key, Policy policy) {
		Decision decision;
		try {
			decision = limiter.tryAcquire(key, policy.limit(), policy.window());
		}
		catch (DataAccessException e) {
			// Fail open: with Redis down, working without limits beats refusing every request.
			log.error("Rate limiter unavailable, allowing the request: {}", e.toString());
			return;
		}
		if (!decision.allowed()) {
			throw new RateLimitExceededException(decision.retryAfter());
		}
	}
}
