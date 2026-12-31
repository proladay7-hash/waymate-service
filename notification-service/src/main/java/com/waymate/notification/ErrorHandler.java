package com.waymate.notification;


import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Errors look the same as those of waymate-service, so the app does not notice that there are two servers. */
@RestControllerAdvice
@Slf4j
public class ErrorHandler {

	@ExceptionHandler(AccessDeniedException.class)
	public ResponseEntity<Map<String, Object>> forbidden(AccessDeniedException e, HttpServletRequest request) {
		return clientError(HttpStatus.FORBIDDEN, "FORBIDDEN", e.getMessage(), request);
	}

	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException e, HttpServletRequest request) {
		return clientError(HttpStatus.BAD_REQUEST, "BAD_REQUEST", e.getMessage(), request);
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException e, HttpServletRequest request) {
		return clientError(HttpStatus.BAD_REQUEST, "MALFORMED_BODY", "Request body is missing or is not valid JSON.", request);
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ResponseEntity<Map<String, Object>> wrongType(MethodArgumentTypeMismatchException e, HttpServletRequest request) {
		return clientError(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "Invalid value for parameter '" + e.getName() + "'.", request);
	}

	@ExceptionHandler({CannotCreateTransactionException.class, DataAccessResourceFailureException.class})
	public ResponseEntity<Map<String, Object>> databaseDown(Exception e, HttpServletRequest request) {
		log.error("Database unavailable on {} {}", request.getMethod(), request.getRequestURI(), e);
		return respond(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "The service is temporarily unavailable. Please try again.");
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<Map<String, Object>> unexpected(Exception e, HttpServletRequest request) {
		// Spring's own web exceptions (404, 405, missing parameter, ...) already know their status
		if (e instanceof ErrorResponse known && known.getStatusCode().is4xxClientError()) {
			HttpStatus status = HttpStatus.valueOf(known.getStatusCode().value());
			return clientError(status, status.name(), known.getBody().getDetail(), request);
		}
		log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), e);
		return respond(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Something went wrong. Please try again.");
	}

	private static ResponseEntity<Map<String, Object>> clientError(HttpStatus status, String code, String message, HttpServletRequest request) {
		log.warn("{} {} -> {} {}: {}", request.getMethod(), request.getRequestURI(), status.value(), code, message);
		return respond(status, code, message);
	}

	private static ResponseEntity<Map<String, Object>> respond(HttpStatus status, String code, String message) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("success", false);
		body.put("status", status.value());
		body.put("error", status.getReasonPhrase());
		body.put("code", code);
		body.put("message", message != null ? message : status.getReasonPhrase());
		body.put("timestamp", Instant.now().toString());
		return ResponseEntity.status(status).body(body);
	}
}
