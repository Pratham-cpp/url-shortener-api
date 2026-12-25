package com.example.shortener.link;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;

import com.example.shortener.common.ApiException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UrlValidatorTest {

	private static UrlValidator resolvingTo(String... addresses) {
		return new UrlValidator(host -> {
			InetAddress[] result = new InetAddress[addresses.length];
			for (int i = 0; i < addresses.length; i++) {
				result[i] = InetAddress.getByName(addresses[i]);
			}
			return result;
		});
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://example.com", "http://example.com:8080/a?b=c#d", "HTTPS://EXAMPLE.COM/" })
	void acceptsPublicHttpUrls(String url) {
		assertThatCode(() -> resolvingTo("93.184.215.14", "2606:4700::1").validate(url)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@ValueSource(strings = { "javascript:alert(1)", "ftp://example.com", "data:text/html,x", "file:///etc/passwd",
			"example.com", "//example.com", "https://", "https:///path", "not a url", "https://bank.com@evil.com/",
			"https://example.com/\r\nSet-Cookie: a=b" })
	void rejectsOtherSchemesAndMalformedUrls(String url) {
		assertThatThrownBy(() -> resolvingTo("93.184.215.14").validate(url)).isInstanceOf(ApiException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.169.254", "0.0.0.0",
			"0.1.2.3", "100.64.0.1", "224.0.0.1", "255.255.255.255", "::1", "::", "fe80::1", "fd00::1",
			"::ffff:127.0.0.1" })
	void rejectsHostsThatResolveToPrivateAddresses(String address) {
		assertThatThrownBy(() -> resolvingTo(address).validate("https://innocent.example")).isInstanceOf(ApiException.class);
	}

	@Test
	void rejectsWhenAnyOfSeveralAddressesIsPrivate() {
		assertThatThrownBy(() -> resolvingTo("93.184.215.14", "10.0.0.1").validate("https://mixed.example"))
			.isInstanceOf(ApiException.class);
	}

	@Test
	void realResolverRejectsLiteralPrivateAddresses() {
		UrlValidator real = new UrlValidator(new HostResolver.Dns());
		for (String host : new String[] { "127.0.0.1", "[::1]", "192.168.0.1", "2130706433", "0x7f000001" }) {
			assertThatThrownBy(() -> real.validate("http://" + host + "/")).isInstanceOf(ApiException.class);
		}
	}
}
