package com.waymate.service.identity;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.UnauthorizedException;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CurrentUserServiceTest {

	private final UUID me = UUID.randomUUID();

	@Test
	@DisplayName("requireSelf accepts the caller's own id and requests without an id")
	void requireSelf_Self() {
		CurrentUserService currentUser = TestLogin.as(me);

		assertEquals(me, currentUser.requireSelf(me));
		assertEquals(me, currentUser.requireSelf(null));
	}

	@Test
	@DisplayName("requireSelf refuses another rider's id")
	void requireSelf_Other() {
		CurrentUserService currentUser = TestLogin.as(me);

		assertThrows(ForbiddenException.class, () -> currentUser.requireSelf(UUID.randomUUID()));
	}

	@Test
	@DisplayName("without a session nobody is signed in")
	void requireUserId_Anonymous() {
		SecurityContextHolder.clearContext();

		assertThrows(UnauthorizedException.class, () -> new CurrentUserService(null).requireUserId());
	}
}
