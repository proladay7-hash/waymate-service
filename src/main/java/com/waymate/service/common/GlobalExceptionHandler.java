package com.waymate.service.common;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * Single place where exceptions become HTTP responses.
 *
 * <p>Expected client errors are logged at WARN without a stack trace. Anything unexpected is logged at
 * ERROR with the full trace, while the client only receives a generic message (no internals leak out).
 * Every body carries {@code success=false} and {@code message}, the shape the mobile app already reads.
 */
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

	@ExceptionHandler(RateLimitException.class)
	public ResponseEntity<Map<String, Object>> handleRateLimitException(RateLimitException ex, HttpServletRequest request) {
		log.warn("Rate limited {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
		Map<String, Object> body = body(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED", ex.getMessage());
		body.put("retryAfterSeconds", ex.getRetryAfterSeconds());
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
			.header("Retry-After", String.valueOf(ex.getRetryAfterSeconds()))
			.body(body);
	}

	@ExceptionHandler(UnauthorizedException.class)
	public ResponseEntity<Map<String, Object>> handleUnauthorized(UnauthorizedException ex, HttpServletRequest request) {
		return clientError(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", ex.getMessage(), request);
	}

	@ExceptionHandler(ForbiddenException.class)
	public ResponseEntity<Map<String, Object>> handleForbidden(ForbiddenException ex, HttpServletRequest request) {
		return clientError(HttpStatus.FORBIDDEN, "FORBIDDEN", ex.getMessage(), request);
	}

	@ExceptionHandler(PremiumRequiredException.class)
	public ResponseEntity<Map<String, Object>> handlePremiumRequired(PremiumRequiredException ex, HttpServletRequest request) {
		return clientError(HttpStatus.PAYMENT_REQUIRED, "PREMIUM_REQUIRED", ex.getMessage(), request);
	}

	@ExceptionHandler(UpstreamException.class)
	public ResponseEntity<Map<String, Object>> handleUpstream(UpstreamException ex, HttpServletRequest request) {
		return clientError(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE", ex.getMessage(), request);
	}

	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException ex, HttpServletRequest request) {
		return clientError(HttpStatus.BAD_REQUEST, "BAD_REQUEST", ex.getMessage(), request);
	}

	@ExceptionHandler(IllegalStateException.class)
	public ResponseEntity<Map<String, Object>> handleIllegalState(IllegalStateException ex, HttpServletRequest request) {
		// Raised by libraries as well as by our own code, so keep the trace for diagnosis.
		log.error("Conflict on {} {}", request.getMethod(), request.getRequestURI(), ex);
		return respond(HttpStatus.CONFLICT, "CONFLICT", "The request conflicts with the current state.");
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<Map<String, Object>> handleUnreadableBody(HttpMessageNotReadableException ex, HttpServletRequest request) {
		return clientError(HttpStatus.BAD_REQUEST, "MALFORMED_BODY", "Request body is missing or is not valid JSON.", request);
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ResponseEntity<Map<String, Object>> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
		return clientError(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "Invalid value for parameter '" + ex.getName() + "'.", request);
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ResponseEntity<Map<String, Object>> handleUploadTooLarge(MaxUploadSizeExceededException ex, HttpServletRequest request) {
		return clientError(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE", "The uploaded file is too large.", request);
	}

	/** A unique or foreign key said no, or another request changed the same data at the same moment. */
	@ExceptionHandler({DataIntegrityViolationException.class, ConcurrencyFailureException.class})
	public ResponseEntity<Map<String, Object>> handleDataConflict(DataAccessException ex, HttpServletRequest request) {
		log.warn("Data conflict on {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMostSpecificCause().getMessage());
		return respond(HttpStatus.CONFLICT, "CONFLICT", "The data was changed at the same moment or does not fit. Please try again.");
	}

	@ExceptionHandler({CannotCreateTransactionException.class, DataAccessResourceFailureException.class})
	public ResponseEntity<Map<String, Object>> handleDatabaseDown(Exception ex, HttpServletRequest request) {
		log.error("Data store unavailable on {} {}", request.getMethod(), request.getRequestURI(), ex);
		return respond(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "The service is temporarily unavailable. Please try again.");
	}

	@ExceptionHandler(DataAccessException.class)
	public ResponseEntity<Map<String, Object>> handleDataAccess(DataAccessException ex, HttpServletRequest request) {
		log.error("Data access error on {} {}", request.getMethod(), request.getRequestURI(), ex);
		return respond(HttpStatus.INTERNAL_SERVER_ERROR, "DATA_ERROR", "Could not read or save data. Please try again.");
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex, HttpServletRequest request) {
		// Spring's own web exceptions (404, 405, missing parameter, ...) already know their status.
		if (ex instanceof ErrorResponse springError) {
			HttpStatusCode code = springError.getStatusCode();
			HttpStatus status = HttpStatus.resolve(code.value());
			if (status != null && status.is4xxClientError()) {
				return clientError(status, status.name(), springError.getBody().getDetail(), request);
			}
		}
		log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
		return respond(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Something went wrong. Please try again.");
	}

	private ResponseEntity<Map<String, Object>> clientError(HttpStatus status, String code, String message, HttpServletRequest request) {
		log.warn("{} {} -> {} {}: {}", request.getMethod(), request.getRequestURI(), status.value(), code, message);
		return respond(status, code, message);
	}

	private ResponseEntity<Map<String, Object>> respond(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).body(body(status, code, message));
	}

	private Map<String, Object> body(HttpStatus status, String code, String message) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("success", false);
		body.put("status", status.value());
		body.put("error", status.getReasonPhrase());
		body.put("code", code);
		body.put("message", message != null ? message : status.getReasonPhrase());
		body.put("timestamp", Instant.now().toString());
		return body;
	}
}
