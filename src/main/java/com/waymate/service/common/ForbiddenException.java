package com.waymate.service.common;

/** Thrown when the signed-in rider asks for something that belongs to somebody else (HTTP 403). */
public class ForbiddenException extends RuntimeException {

	public ForbiddenException(String message) {
		super(message);
	}
}
