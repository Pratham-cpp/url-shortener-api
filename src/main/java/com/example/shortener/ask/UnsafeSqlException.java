package com.example.shortener.ask;

import com.example.shortener.common.ApiException;

import org.springframework.http.HttpStatus;

/** Thrown by {@link SqlGuard} when a query may not run. The reason is shown to the user and logged. */
class UnsafeSqlException extends ApiException {

	UnsafeSqlException(String reason) {
		super(HttpStatus.UNPROCESSABLE_CONTENT, "unsafe_sql", reason);
	}
}
