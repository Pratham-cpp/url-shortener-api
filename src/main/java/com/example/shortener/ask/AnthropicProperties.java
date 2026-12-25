package com.example.shortener.ask;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.anthropic")
public record AnthropicProperties(String baseUrl, String apiKey, String model, Duration timeout) {

	boolean isConfigured() {
		return apiKey != null && !apiKey.isBlank();
	}

	@Override
	public String toString() {
		return "AnthropicProperties[model=" + model + "]"; // the key must never reach a log
	}
}
