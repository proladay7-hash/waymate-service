package com.waymate.service.chat;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Spring WebSocket Configuration registering the real-time Chat endpoint.
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

	private final ChatWebSocketHandler chatWebSocketHandler;
	private final WebSocketAuthInterceptor webSocketAuthInterceptor;

	@Override
	public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
		// Any origin is fine: the caller is identified by a token, not by a cookie a foreign page could reuse.
		registry.addHandler(chatWebSocketHandler, "/ws/chat")
			.addInterceptors(webSocketAuthInterceptor)
			.setAllowedOriginPatterns("*");
	}
}
