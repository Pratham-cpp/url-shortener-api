package com.example.shortener.link;

import java.net.InetAddress;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Every host is public in integration tests, except the ones named "internal". */
@TestConfiguration(proxyBeanMethods = false)
public class TestDns {

	@Bean
	@Primary
	HostResolver testHostResolver() {
		return host -> new InetAddress[] {
				InetAddress.getByName(host.startsWith("internal") ? "10.0.0.1" : "93.184.215.14") };
	}
}
