package com.example.shortener.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpTest {

	private static ClientIp behind(int proxies) {
		return new ClientIp(new RateLimitProperties(proxies, null, null, null), "a secret for tests only, 32 bytes+");
	}

	private static MockHttpServletRequest request(String remote, String forwardedFor) {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr(remote);
		if (forwardedFor != null) {
			request.addHeader("X-Forwarded-For", forwardedFor);
		}
		return request;
	}

	@Test
	void withoutProxiesTheHeaderIsIgnored() {
		assertThat(behind(0).address(request("203.0.113.9", "1.1.1.1"))).isEqualTo("203.0.113.9");
	}

	@Test
	void behindOneProxyFakeEntriesOnTheLeftAreIgnored() {
		assertThat(behind(1).address(request("10.0.0.1", "1.1.1.1, 203.0.113.9"))).isEqualTo("203.0.113.9");
	}

	@Test
	void behindTwoProxies() {
		assertThat(behind(2).address(request("10.0.0.1", "1.1.1.1, 203.0.113.9, 10.0.0.2"))).isEqualTo("203.0.113.9");
		assertThat(behind(2).address(request("10.0.0.1", "203.0.113.9"))).isEqualTo("203.0.113.9");
	}

	@Test
	void hashIsStableAndHidesTheAddress() {
		ClientIp ip = behind(0);
		String hash = ip.hashed(request("203.0.113.9", null));
		assertThat(hash).isEqualTo(ip.hashed(request("203.0.113.9", null))).doesNotContain("203");
		assertThat(hash).isNotEqualTo(ip.hashed(request("203.0.113.10", null)));
	}
}
