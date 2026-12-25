package com.example.shortener.link;

import java.net.InetAddress;
import java.net.UnknownHostException;

import org.springframework.stereotype.Component;

/** DNS lookup behind an interface, so tests do not need the network. */
interface HostResolver {

	InetAddress[] resolve(String host) throws UnknownHostException;

	@Component
	class Dns implements HostResolver {

		@Override
		public InetAddress[] resolve(String host) throws UnknownHostException {
			return InetAddress.getAllByName(host);
		}
	}
}
