package com.waymate.service.common;

/** Thrown when a paid feature is used by an account without an active Premium plan (HTTP 402). */
public class PremiumRequiredException extends RuntimeException {

	public PremiumRequiredException(String message) {
		super(message);
	}
}
