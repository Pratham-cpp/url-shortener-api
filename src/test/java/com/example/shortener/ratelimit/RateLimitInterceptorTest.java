package com.example.shortener.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.Principal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.example.shortener.common.ApiExceptionHandler;
import com.example.shortener.ratelimit.RateLimitProperties.Policy;
import com.example.shortener.ratelimit.RateLimiter.Decision;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tests which limit applies and the 429 response, with a fake limiter. No Spring context needed. */
class RateLimitInterceptorTest {

	private final List<String> calls = new ArrayList<>();

	@RestController
	static class Endpoints {

		@GetMapping({ "/abc123", "/api/v1/links" })
		void read() {
		}

		@PostMapping({ "/api/v1/auth/login", "/api/v1/links" })
		void write() {
		}
	}

	private MockMvc with(RateLimiter limiter) {
		RateLimitProperties props = new RateLimitProperties(0, new Policy(10, Duration.ofMinutes(1)),
				new Policy(120, Duration.ofMinutes(1)), new Policy(20, Duration.ofMinutes(1)));
		RateLimiter recording = (key, limit, window) -> {
			calls.add(key.substring(0, key.indexOf(':') + 1) + limit);
			return limiter.tryAcquire(key, limit, window);
		};
		return MockMvcBuilders.standaloneSetup(new Endpoints())
			.setControllerAdvice(new ApiExceptionHandler())
			.addInterceptors(new RateLimitInterceptor(recording, props, new ClientIp(props, "secret")))
			.build();
	}

	@Test
	void eachKindOfRequestUsesItsOwnLimit() throws Exception {
		MockMvc mvc = with((k, l, w) -> Decision.ALLOWED);
		Principal user = () -> "42";
		mvc.perform(post("/api/v1/auth/login")).andExpect(status().isOk());
		mvc.perform(post("/api/v1/links").principal(user)).andExpect(status().isOk());
		mvc.perform(get("/abc123")).andExpect(status().isOk());
		mvc.perform(get("/api/v1/links").principal(user)).andExpect(status().isOk()); // reading is not limited
		assertThat(calls).containsExactly("login:10", "create-link:20", "redirect:120");
	}

	@Test
	void refusedRequestGets429WithRetryAfterRoundedUp() throws Exception {
		with((k, l, w) -> new Decision(false, Duration.ofMillis(2300))).perform(get("/abc123"))
			.andExpect(status().isTooManyRequests())
			.andExpect(header().string("Retry-After", "3"))
			.andExpect(jsonPath("$.code").value("rate_limited"));
	}

	@Test
	void redisOutageLetsRequestsThrough() throws Exception {
		with((k, l, w) -> {
			throw new QueryTimeoutException("redis is down");
		}).perform(get("/abc123")).andExpect(status().isOk());
	}
}
