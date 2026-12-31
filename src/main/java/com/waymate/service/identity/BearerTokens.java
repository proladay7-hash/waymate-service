package com.waymate.service.identity;

import java.util.Optional;

/** Reads the token out of an {@code Authorization} header. */
public final class BearerTokens {

	private static final String BEARER = "Bearer ";

	private BearerTokens() {
	}

	public static Optional<String> fromHeader(String header) {
		if (header == null || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
			return Optional.empty();
		}
		return Optional.of(header.substring(BEARER.length()).trim()).filter(token -> !token.isEmpty());
	}
}
