package com.waymate.service.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.agent.AiAgentBridgeService;
import com.waymate.service.common.AsyncConfig;
import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.RedisRateLimiterService;
import com.waymate.service.identity.JwtService;
import java.io.IOException;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.SubProtocolCapable;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * WebSocket endpoint for chat, typing indicators, delivery status, live notifications and SOS alerts.
 *
 * <p>Events go through Redis Pub/Sub so they reach users connected to any server instance; each instance
 * then delivers to its own sessions. If Redis is down, delivery falls back to this instance only.
 *
 * <p>The acting rider always comes from the token checked by {@link WebSocketAuthInterceptor}. User ids
 * inside packets are ignored.
 */
@Component
@Slf4j
public class ChatWebSocketHandler extends TextWebSocketHandler implements SubProtocolCapable {

	private static final UUID AI_BOT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private static final String AI_BOT_NAME = "WayMate AI Assistant";
	private static final String AI_BOT_AVATAR = "https://images.unsplash.com/photo-1618005182384-a83a8bd57fbe?auto=format&fit=crop&w=200&q=80";
	private static final int SEND_TIME_LIMIT_MS = 10_000;
	private static final int SEND_BUFFER_BYTES = 512 * 1024;

	private final ChatService chatService;
	private final AiAgentBridgeService aiAgentBridgeService;
	private final ObjectMapper objectMapper;
	private final RedisChatPublisher redisChatPublisher;
	private final RedisRateLimiterService rateLimiterService;
	private final ChatPushService chatPushService;
	private final Executor aiExecutor;

	/** sessionId -> session */
	private final Map<String, WebSocketSession> activeSessions = new ConcurrentHashMap<>();
	/** userId -> sessionIds (one user can be connected from several devices) */
	private final Map<String, Set<String>> userToSessions = new ConcurrentHashMap<>();
	/** roomId -> sessionIds currently viewing the room */
	private final Map<String, Set<String>> roomSubscribers = new ConcurrentHashMap<>();
	private final Map<String, String> sessionToUser = new ConcurrentHashMap<>();
	private final Map<String, String> sessionToRoom = new ConcurrentHashMap<>();

	public ChatWebSocketHandler(
		ChatService chatService,
		AiAgentBridgeService aiAgentBridgeService,
		ObjectMapper objectMapper,
		@Lazy RedisChatPublisher redisChatPublisher,
		RedisRateLimiterService rateLimiterService,
		ChatPushService chatPushService,
		@Qualifier(AsyncConfig.AI_EXECUTOR) Executor aiExecutor
	) {
		this.chatService = chatService;
		this.aiAgentBridgeService = aiAgentBridgeService;
		this.objectMapper = objectMapper;
		this.redisChatPublisher = redisChatPublisher;
		this.rateLimiterService = rateLimiterService;
		this.chatPushService = chatPushService;
		this.aiExecutor = aiExecutor;
	}

	@Override
	public List<String> getSubProtocols() {
		return List.of(WebSocketAuthInterceptor.PROTOCOL);
	}

	// ---------------------------------------------------------------- connection lifecycle

	@Override
	public void afterConnectionEstablished(WebSocketSession session) {
		String sessionId = session.getId();
		String userId = rider(session).toString();
		// A raw session must not be written to by two threads at once. The decorator queues messages and
		// drops clients that are too slow to read them, so they cannot hold up everybody else.
		activeSessions.put(sessionId, new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, SEND_BUFFER_BYTES));
		sessionToUser.put(sessionId, userId);
		addTo(userToSessions, userId, sessionId);
		log.info("WebSocket connected: session={}, user={}", sessionId, userId);
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		String sessionId = session.getId();
		activeSessions.remove(sessionId);
		removeFrom(userToSessions, sessionToUser.remove(sessionId), sessionId);
		removeFrom(roomSubscribers, sessionToRoom.remove(sessionId), sessionId);
		log.info("WebSocket disconnected: session={}, status={}", sessionId, status);
	}

	@Override
	public void handleTransportError(WebSocketSession session, Throwable exception) {
		log.debug("WebSocket transport error on session {}: {}", session.getId(), exception.getMessage());
	}

	private static UUID rider(WebSocketSession session) {
		return login(session).userId();
	}

	private static JwtService.Session login(WebSocketSession session) {
		return (JwtService.Session) session.getAttributes().get(WebSocketAuthInterceptor.SESSION);
	}

	// ---------------------------------------------------------------- incoming packets

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		if (Instant.now().isAfter(login(session).expiresAt())) {
			closeExpired(session);
			return;
		}
		try {
			JsonNode json = objectMapper.readTree(message.getPayload());
			String type = text(json, "type", "");
			switch (type) {
				// Sent by older app versions. The rider is already known from the token.
				case "IDENTIFY" -> log.trace("IDENTIFY ignored");
				case "JOIN_ROOM" -> handleJoinRoom(session, json);
				case "LEAVE_ROOM" -> handleLeaveRoom(session);
				case "SEND_MESSAGE" -> handleSendMessage(session, json);
				case "MESSAGE_STATUS" -> handleMessageStatus(session, json);
				case "TYPING" -> handleTyping(session, json);
				case "PING" -> send(session.getId(), Map.of("type", "PONG"));
				default -> log.debug("Unknown websocket packet type: {}", type);
			}
		} catch (ForbiddenException e) {
			log.warn("Refused websocket packet of user {}: {}", rider(session), e.getMessage());
			send(session.getId(), Map.of("type", "ERROR", "code", "FORBIDDEN", "message", e.getMessage()));
		} catch (IllegalArgumentException | IOException e) {
			log.warn("Rejected websocket packet from session {}: {}", session.getId(), e.getMessage());
			send(session.getId(), Map.of("type", "ERROR", "code", "BAD_REQUEST", "message", "Invalid request."));
		} catch (Exception e) {
			log.error("Error processing websocket packet from session {}", session.getId(), e);
			send(session.getId(), Map.of("type", "ERROR", "code", "INTERNAL_ERROR", "message", "Something went wrong. Please try again."));
		}
	}

	private void closeExpired(WebSocketSession session) {
		try {
			session.close(CloseStatus.POLICY_VIOLATION.withReason("Session expired"));
		} catch (IOException e) {
			log.debug("Could not close expired session {}: {}", session.getId(), e.getMessage());
		}
	}

	private void handleJoinRoom(WebSocketSession session, JsonNode json) {
		String roomId = text(json, "roomId", null);
		if (roomId == null) {
			return;
		}
		chatService.requireMember(UUID.fromString(roomId), rider(session));
		String sessionId = session.getId();
		String previousRoom = sessionToRoom.put(sessionId, roomId);
		if (previousRoom != null && !previousRoom.equals(roomId)) {
			removeFrom(roomSubscribers, previousRoom, sessionId);
		}
		addTo(roomSubscribers, roomId, sessionId);
		log.debug("Session {} joined room {}", sessionId, roomId);
		send(sessionId, Map.of("type", "ROOM_JOINED", "roomId", roomId, "timestamp", Instant.now().toString()));
	}

	private void handleLeaveRoom(WebSocketSession session) {
		removeFrom(roomSubscribers, sessionToRoom.remove(session.getId()), session.getId());
	}

	private void handleSendMessage(WebSocketSession session, JsonNode json) {
		UUID roomId = uuid(json, "roomId");
		UUID senderId = rider(session);

		// Anti-spam: max 30 chat messages per minute
		if (!rateLimiterService.allowChatMessage(senderId.toString())) {
			log.warn("Rate limit exceeded for chat sender {}", senderId);
			send(session.getId(), Map.of(
				"type", "ERROR",
				"code", "RATE_LIMIT_EXCEEDED",
				"message", "You are sending messages too quickly. Please wait a moment."
			));
			return;
		}

		Message saved = chatService.sendMessage(senderId, Message.builder()
			.roomId(roomId)
			.content(text(json, "content", ""))
			.type(text(json, "msgType", "TEXT"))
			.mediaUrl(text(json, "mediaUrl", null))
			.metadataJson(text(json, "metadataJson", null))
			.build());
		broadcastNewMessage(roomId, saved);
	}

	private void handleMessageStatus(WebSocketSession session, JsonNode json) {
		UUID messageId = uuid(json, "messageId");
		String userId = rider(session).toString();
		Message updated = chatService.updateMessageStatus(messageId, text(json, "status", null), rider(session));
		String roomId = updated.getRoomId().toString();
		publishToRoom(roomId, session.getId(), "MESSAGE_STATUS", Map.of(
			"type", "MESSAGE_STATUS_UPDATE",
			"messageId", messageId.toString(),
			"status", updated.getStatus(),
			"userId", userId,
			"roomId", roomId
		));
	}

	private void handleTyping(WebSocketSession session, JsonNode json) {
		String roomId = text(json, "roomId", null);
		if (roomId == null) {
			return;
		}
		// Joining the room checked the membership.
		if (!roomId.equals(sessionToRoom.get(session.getId()))) {
			chatService.requireMember(UUID.fromString(roomId), rider(session));
		}
		publishToRoom(roomId, session.getId(), "USER_TYPING", Map.of(
			"type", "USER_TYPING",
			"roomId", roomId,
			"userId", rider(session).toString(),
			"userName", text(json, "userName", "Rider"),
			"isTyping", json.path("isTyping").asBoolean(false)
		));
	}

	// ---------------------------------------------------------------- outgoing events

	/**
	 * The one path every saved message takes, whether it arrived by WebSocket, REST, upload or from the AI:
	 * live delivery to open apps, push notification to the other members' phones, and the AI assistant's
	 * answer when it is mentioned.
	 */
	public void broadcastNewMessage(UUID roomId, Message message) {
		String room = roomId.toString();
		if (!redisChatPublisher.publishNewMessage(room, null, message)) {
			broadcastToLocalRoom(room, null, Map.of("type", "NEW_MESSAGE", "message", message));
		}
		chatPushService.notifyNewMessage(message);

		if (!AI_BOT_ID.equals(message.getSenderId()) && aiAgentBridgeService.containsAiMention(message.getContent())) {
			String senderId = message.getSenderId() != null ? message.getSenderId().toString() : null;
			aiExecutor.execute(() -> replyAsAssistant(roomId, message.getContent(), senderId));
		}
	}

	private void replyAsAssistant(UUID roomId, String userText, String userId) {
		String room = roomId.toString();
		publishAiTyping(room, true);
		try {
			String answer = aiAgentBridgeService.queryAiAgent(aiAgentBridgeService.extractAiPrompt(userText), room, userId);
			Message saved = chatService.saveMessage(Message.builder()
				.roomId(roomId)
				.senderId(AI_BOT_ID)
				.senderName(AI_BOT_NAME)
				.senderAvatar(AI_BOT_AVATAR)
				.content(answer)
				.type("AI_RESPONSE")
				.status("SENT")
				.createdAt(Instant.now())
				.build());
			broadcastNewMessage(roomId, saved);
		} catch (Exception e) {
			log.error("Could not produce an AI answer in room {}", room, e);
		} finally {
			publishAiTyping(room, false);
		}
	}

	private void publishAiTyping(String roomId, boolean typing) {
		publishToRoom(roomId, null, "AI_TYPING", Map.of("type", "AI_TYPING", "roomId", roomId, "isTyping", typing));
	}

	public void broadcastToRoom(String roomId, Map<String, Object> payload) {
		publishToRoom(roomId, null, "ROOM_BROADCAST", payload);
	}

	/** Sends the full-screen SOS alert to the given riders. */
	public void broadcastSosAlert(Map<String, Object> sos, List<UUID> targetUserIds) {
		if (targetUserIds.isEmpty()) {
			return;
		}
		Map<String, Object> packet = Map.of("type", "SOS_ALERT", "sos", sos);
		List<String> targets = targetUserIds.stream().map(UUID::toString).toList();
		if (!redisChatPublisher.publishSosAlert(packet, targets)) {
			broadcastToLocalSos(packet, targets);
		}
		log.info("Broadcast SOS {} to {} riders", sos.get("id"), targets.size());
	}

	private void publishToRoom(String roomId, String excludedSessionId, String eventType, Map<String, Object> payload) {
		if (!redisChatPublisher.publishRoomEvent(roomId, excludedSessionId, eventType, payload)) {
			broadcastToLocalRoom(roomId, excludedSessionId, payload);
		}
	}

	// ---------------------------------------------------------------- delivery to sessions on this instance

	/** Everyone viewing the room plus every connected member of it. Also called by RedisChatSubscriber. */
	public void broadcastToLocalRoom(String roomId, String excludedSessionId, Map<String, Object> payload) {
		Set<String> targets = new HashSet<>(roomSubscribers.getOrDefault(roomId, Set.of()));
		try {
			for (String memberId : chatService.getRoomMemberIds(UUID.fromString(roomId))) {
				targets.addAll(userToSessions.getOrDefault(memberId, Set.of()));
			}
		} catch (Exception e) {
			log.warn("Could not resolve members of room {}: {}", roomId, e.getMessage());
		}
		if (excludedSessionId != null) {
			targets.remove(excludedSessionId);
		}
		sendToSessions(targets, payload);
	}

	public void sendToLocalUser(String userId, Map<String, Object> payload) {
		sendToSessions(userToSessions.getOrDefault(userId, Set.of()), payload);
	}

	public void broadcastToLocalSos(Map<String, Object> packet, Collection<String> targetUserIds) {
		Set<String> targets = new HashSet<>();
		for (String userId : targetUserIds != null ? targetUserIds : List.<String>of()) {
			targets.addAll(userToSessions.getOrDefault(userId, Set.of()));
		}
		sendToSessions(targets, packet);
	}

	private void send(String sessionId, Map<String, Object> payload) {
		sendToSessions(Set.of(sessionId), payload);
	}

	private void sendToSessions(Collection<String> sessionIds, Map<String, Object> payload) {
		if (sessionIds.isEmpty()) {
			return;
		}
		TextMessage message;
		try {
			message = new TextMessage(objectMapper.writeValueAsString(payload));
		} catch (IOException e) {
			log.error("Could not serialise websocket packet {}", payload.get("type"), e);
			return;
		}
		for (String sessionId : sessionIds) {
			WebSocketSession session = activeSessions.get(sessionId);
			if (session == null || !session.isOpen()) {
				continue;
			}
			// One broken connection must not stop delivery to the remaining sessions.
			try {
				session.sendMessage(message);
			} catch (Exception e) {
				log.debug("Could not deliver to session {}: {}", sessionId, e.getMessage());
			}
		}
	}

	// ---------------------------------------------------------------- helpers

	private static void addTo(Map<String, Set<String>> index, String key, String sessionId) {
		index.compute(key, (k, sessions) -> {
			Set<String> updated = sessions != null ? sessions : ConcurrentHashMap.newKeySet();
			updated.add(sessionId);
			return updated;
		});
	}

	private static void removeFrom(Map<String, Set<String>> index, String key, String sessionId) {
		if (key != null) {
			index.computeIfPresent(key, (k, sessions) -> {
				sessions.remove(sessionId);
				return sessions.isEmpty() ? null : sessions;
			});
		}
	}

	private static String text(JsonNode json, String field, String fallback) {
		JsonNode value = json.get(field);
		if (value == null || value.isNull()) {
			return fallback;
		}
		String text = value.asText();
		return text.isBlank() ? fallback : text;
	}

	private static UUID uuid(JsonNode json, String field) {
		String value = text(json, field, null);
		if (value == null) {
			throw new IllegalArgumentException(field + " is required");
		}
		return UUID.fromString(value);
	}
}
