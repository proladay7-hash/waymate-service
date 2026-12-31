package com.waymate.service.identity;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.UnauthorizedException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Resolves the caller from the signed JWT. Endpoints must take the acting rider from here and never from a
 * request parameter, which anyone can forge.
 */
@Service
@RequiredArgsConstructor
public class CurrentUserService {

	private final JwtService jwtService;

	/** The signed-in rider, as established by {@link JwtAuthenticationFilter}. */
	public UUID requireUserId() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof UUID userId) {
			return userId;
		}
		throw new UnauthorizedException("Please sign in to continue.");
	}

	/**
	 * For requests that still name the acting rider.
	 *
	 * @param claimedUserId the id from the request; may be {@code null}
	 * @return the signed-in rider
	 * @throws ForbiddenException when the request names somebody else
	 */
	public UUID requireSelf(UUID claimedUserId) {
		UUID userId = requireUserId();
		if (claimedUserId != null && !claimedUserId.equals(userId)) {
			throw new ForbiddenException("You can only do this for your own account.");
		}
		return userId;
	}

	/** @throws UnauthorizedException when the token is missing, expired, forged or has no user id */
	public UUID requireUserId(String authorizationHeader) {
		String token = BearerTokens.fromHeader(authorizationHeader)
			.orElseThrow(() -> new UnauthorizedException("Please sign in to continue."));
		return jwtService.findSession(token)
			.orElseThrow(() -> new UnauthorizedException("Your session has expired. Please sign in again."))
			.userId();
	}
}
