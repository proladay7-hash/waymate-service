package com.waymate.notification;


import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Shows a notification at once in apps that are open.
 *
 * <p>The WebSocket connections belong to waymate-service, whose instances all listen to this Redis channel.
 * The format is {@code ChatPubSubEvent} there.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class LiveDelivery {

	private static final String CHANNEL = "waymate:chat:events";

	private final StringRedisTemplate redis;
	private final ObjectMapper objectMapper;

	/** Never throws: the notification is already stored, so the rider still finds it in the app. */
	public void send(UUID userId, Map<String, Object> packet) {
		try {
			redis.convertAndSend(CHANNEL, objectMapper.writeValueAsString(Map.of(
				"type", "USER_EVENT",
				"targetUserIds", List.of(userId.toString()),
				"payload", packet)));
		} catch (Exception e) {
			log.error("Could not deliver a notification live to user {}: {}", userId, e.toString());
		}
	}
}
