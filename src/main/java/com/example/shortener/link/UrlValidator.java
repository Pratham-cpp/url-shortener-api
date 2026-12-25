package com.example.shortener.link;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;

import com.example.shortener.common.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Decides which destinations may be shortened: http or https, pointing at a public address.
 * This server never fetches the URL, so the address check is about not handing out links into
 * private networks. It runs once, at creation; DNS can change later.
 */
@Component
class UrlValidator {

	private final HostResolver resolver;

	UrlValidator(HostResolver resolver) {
		this.resolver = resolver;
	}

	void validate(String url) {
		URI uri;
		try {
			uri = new URI(url);
		}
		catch (URISyntaxException e) {
			throw invalid("This is not a valid URL");
		}
		if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) {
			throw invalid("Only http and https URLs are allowed");
		}
		if (uri.getHost() == null) {
			throw invalid("The URL must contain a host name");
		}
		if (uri.getUserInfo() != null) {
			// https://bank.com@evil.com goes to evil.com and exists mainly to mislead.
			throw invalid("URLs containing a user name or password are not allowed");
		}
		InetAddress[] addresses;
		try {
			addresses = resolver.resolve(uri.getHost());
		}
		catch (UnknownHostException e) {
			throw invalid("The host name could not be found");
		}
		for (InetAddress address : addresses) {
			if (!isPublic(address)) {
				throw invalid("URLs pointing to private addresses are not allowed");
			}
		}
	}

	static boolean isPublic(InetAddress address) {
		if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isLinkLocalAddress()
				|| address.isSiteLocalAddress() || address.isMulticastAddress()) {
			return false;
		}
		byte[] b = address.getAddress();
		int first = b[0] & 0xff;
		int second = b[1] & 0xff;
		if (address instanceof Inet6Address) {
			return (first & 0xfe) != 0xfc;                             // fc00::/7, unique local
		}
		return first != 0                                              // 0.0.0.0/8, "this network"
				&& !(first == 100 && second >= 64 && second <= 127)    // 100.64.0.0/10, carrier NAT
				&& first < 240;                                        // 240.0.0.0/4, reserved
	}

	private static ApiException invalid(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "invalid_url", message);
	}
}
