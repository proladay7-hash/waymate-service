package com.waymate.service.chat;

import com.waymate.service.identity.BearerTokens;
import com.waymate.service.identity.JwtService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Lets only signed-in riders open a WebSocket and remembers who they are.
 *
 * <p>Browsers cannot add an Authorization header to a WebSocket, and a token in the URL would end up in
 * access logs. The app therefore offers two subprotocols: {@value #PROTOCOL} and the token itself. The
 * server answers with the first one only.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class WebSocketAuthInterceptor implements HandshakeInterceptor {

	public static final String PROTOCOL = "bearer";
	public static final String SESSION = "waymate.session";

	private final JwtService jwtService;

	@Override
	public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
	                               Map<String, Object> attributes) {
		Optional<JwtService.Session> session = token(request.getHeaders()).flatMap(jwtService::findSession);
		if (session.isEmpty()) {
			log.warn("Rejected a WebSocket connection without a valid session token");
			response.setStatusCode(HttpStatus.UNAUTHORIZED);
			return false;
		}
		attributes.put(SESSION, session.get());
		return true;
	}

	@Override
	public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler, Exception exception) {
		// Nothing to clean up.
	}

	private static Optional<String> token(HttpHeaders headers) {
		List<String> protocols = new WebSocketHttpHeaders(headers).getSecWebSocketProtocol();
		if (protocols.size() == 2 && PROTOCOL.equals(protocols.get(0))) {
			return Optional.of(protocols.get(1));
		}
		return BearerTokens.fromHeader(headers.getFirst(HttpHeaders.AUTHORIZATION));
	}
}
