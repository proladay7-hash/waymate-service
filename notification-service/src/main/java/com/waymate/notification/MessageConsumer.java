package com.waymate.notification;


import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.notification.Messages.NotificationRequested;
import com.waymate.notification.Messages.PushRequested;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/** Reads the messages of waymate-service. {@link KafkaConfig} decides what happens when one fails. */
@Component
@RequiredArgsConstructor
public class MessageConsumer {

	private final NotificationService notifications;
	private final ObjectMapper objectMapper;

	@KafkaListener(id = "urgent", topics = Messages.URGENT, groupId = "notification-service", concurrency = "3")
	public void onUrgent(@Payload String json, @Header(Messages.EVENT_ID) String eventId) {
		notifications.handle(id(eventId), read(json, NotificationRequested.class));
	}

	@KafkaListener(id = "requested", topics = Messages.REQUESTED, groupId = "notification-service")
	public void onRequested(@Payload String json, @Header(Messages.EVENT_ID) String eventId) {
		notifications.handle(id(eventId), read(json, NotificationRequested.class));
	}

	@KafkaListener(id = "push", topics = Messages.PUSH, groupId = "notification-service")
	public void onPush(@Payload String json, @Header(Messages.EVENT_ID) String eventId) {
		notifications.handle(id(eventId), read(json, PushRequested.class));
	}

	private static UUID id(String eventId) {
		return UUID.fromString(eventId);
	}

	private <T> T read(String json, Class<T> type) {
		try {
			return objectMapper.readValue(json, type);
		} catch (JsonProcessingException e) {
			// Trying again would not help
			throw new IllegalArgumentException("Not a valid " + type.getSimpleName(), e);
		}
	}
}
