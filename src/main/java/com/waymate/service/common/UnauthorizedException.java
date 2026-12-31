package com.waymate.service.common;

/** Thrown when a request needs a valid session token and does not carry one (HTTP 401). */
public class UnauthorizedException extends RuntimeException {

	public UnauthorizedException(String message) {
		super(message);
	}
}
