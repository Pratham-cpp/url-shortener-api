package com.example.shortener.common;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import com.example.shortener.ratelimit.RateLimitExceededException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Every error has the same shape, RFC 9457 "problem details" plus two fields: {@code code}, stable
 * and meant for programs, and {@code requestId}.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	public static ProblemDetail problem(HttpStatusCode status, String code, String detail) {
		ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
		addCommonFields(body, code);
		return body;
	}

	private static void addCommonFields(ProblemDetail body, String code) {
		body.setProperty("code", code);
		body.setProperty("requestId", MDC.get(RequestIdFilter.MDC_KEY));
	}

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ProblemDetail> handle(ApiException e) {
		ProblemDetail body = problem(e.getStatus(), e.getCode(), e.getMessage());
		e.getDetails().forEach(body::setProperty);
		ResponseEntity.BodyBuilder response = ResponseEntity.status(e.getStatus());
		if (e instanceof RateLimitExceededException limited) {
			response.header(HttpHeaders.RETRY_AFTER, Long.toString(limited.getRetryAfterSeconds()));
		}
		return response.body(body);
	}

	/** Anything unexpected: full details in the log, none in the response. */
	@ExceptionHandler(Exception.class)
	ResponseEntity<ProblemDetail> handleUnexpected(Exception e) {
		log.error("Unexpected error", e);
		HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
		return ResponseEntity.status(status).body(problem(status, "internal_error", "Something went wrong on our side"));
	}

	/** Lists which fields were wrong, for example {"email": "must be a well-formed email address"}. */
	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		Map<String, String> fields = new TreeMap<>();
		e.getBindingResult().getFieldErrors().forEach(error -> fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
		ProblemDetail body = problem(status, "invalid_request", "Some fields are not valid");
		body.setProperty("fields", fields);
		return new ResponseEntity<>(body, headers, status);
	}

	/** All of Spring's own exceptions pass through here, so they get the same fields. */
	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception e, Object body, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		ResponseEntity<Object> response = super.handleExceptionInternal(e, body, headers, status, request);
		if (response != null && response.getBody() instanceof ProblemDetail problem) {
			HttpStatus known = HttpStatus.resolve(status.value());
			addCommonFields(problem, status.value() == 400 || known == null ? "invalid_request" : known.name().toLowerCase(Locale.ROOT));
		}
		return response;
	}
}
