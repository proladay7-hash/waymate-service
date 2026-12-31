package com.waymate.service.chat;

import com.waymate.service.identity.JwtService;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WebSocketAuthInterceptorTest {

	private final JwtService jwtService = mock(JwtService.class);
	private final WebSocketAuthInterceptor interceptor = new WebSocketAuthInterceptor(jwtService);
	private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ws/chat");
	private final MockHttpServletResponse response = new MockHttpServletResponse();
	private final Map<String, Object> attributes = new HashMap<>();

	private boolean handshake() {
		return interceptor.beforeHandshake(new ServletServerHttpRequest(request), new ServletServerHttpResponse(response), null, attributes);
	}

	@Test
	@DisplayName("the token offered as subprotocol identifies the rider")
	void acceptsToken() {
		JwtService.Session session = new JwtService.Session(UUID.randomUUID(), Instant.now().plusSeconds(60));
		when(jwtService.findSession("good.token")).thenReturn(Optional.of(session));
		request.addHeader("Sec-WebSocket-Protocol", "bearer, good.token");

		assertTrue(handshake());
		assertEquals(session, attributes.get(WebSocketAuthInterceptor.SESSION));
	}

	@Test
	@DisplayName("a user id in the URL is not a login")
	void rejectsUserIdFromUrl() {
		request.setQueryString("userId=" + UUID.randomUUID());

		assertFalse(handshake());
		assertEquals(401, response.getStatus());
	}

	@Test
	@DisplayName("a forged or expired token is refused")
	void rejectsBadToken() {
		when(jwtService.findSession("bad.token")).thenReturn(Optional.empty());
		request.addHeader("Sec-WebSocket-Protocol", "bearer, bad.token");

		assertFalse(handshake());
		assertTrue(attributes.isEmpty());
	}
}
