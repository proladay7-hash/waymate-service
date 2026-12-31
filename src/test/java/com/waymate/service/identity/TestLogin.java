package com.waymate.service.identity;

import java.util.List;
import java.util.UUID;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Signs a rider in for the current test thread, the way JwtAuthenticationFilter does for a request. */
public final class TestLogin {

	private TestLogin() {
	}

	public static CurrentUserService as(UUID userId) {
		SecurityContextHolder.getContext()
			.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(userId, null, List.of()));
		return new CurrentUserService(null);
	}
}
