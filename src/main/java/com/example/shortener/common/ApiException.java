package com.example.shortener.common;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;

/** An expected failure with an HTTP status and a stable code that clients can switch on. */
public class ApiException extends RuntimeException {

	private final HttpStatus status;
	private final String code;
	private final Map<String, Object> details = new LinkedHashMap<>();

	public ApiException(HttpStatus status, String code, String message) {
		super(message);
		this.status = status;
		this.code = code;
	}

	public HttpStatus getStatus() {
		return status;
	}

	public String getCode() {
		return code;
	}

	/** Adds an extra field to the error response. Null values are left out. */
	public ApiException with(String name, Object value) {
		if (value != null) {
			details.put(name, value);
		}
		return this;
	}

	public Map<String, Object> getDetails() {
		return details;
	}
}
