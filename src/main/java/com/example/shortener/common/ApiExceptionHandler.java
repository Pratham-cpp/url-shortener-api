package com.example.shortener.common;

import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns exceptions into RFC 9457 problem responses. The base class covers Spring's own ones. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ProblemDetail> handle(ApiException e) {
		ProblemDetail body = ProblemDetail.forStatusAndDetail(e.getStatus(), e.getMessage());
		body.setProperty("code", e.getCode());
		return ResponseEntity.status(e.getStatus()).body(body);
	}
}
