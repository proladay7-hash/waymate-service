package com.waymate.notification;


import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;

/** The signed-in rider. The acting rider always comes from the token, never from the request. */
final class Rider {

	private Rider() {
	}

	static UUID of(Jwt token) {
		return UUID.fromString(token.getClaimAsString("id"));
	}

	/** For requests that still name the acting rider. */
	static UUID self(Jwt token, UUID claimedUserId) {
		UUID userId = of(token);
		if (claimedUserId != null && !claimedUserId.equals(userId)) {
			throw new AccessDeniedException("You can only do this for your own account.");
		}
		return userId;
	}
}
