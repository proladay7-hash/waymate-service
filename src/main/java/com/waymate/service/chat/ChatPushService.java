package com.waymate.service.chat;

import com.waymate.service.common.AsyncConfig;
import com.waymate.service.notification.PushRequested;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/** Asks for a phone notification for a chat message to every member of the room except its sender. */
@Service
@Slf4j
public class ChatPushService {

	/** Must match the channel created in the mobile app. */
	private static final String CHANNEL = "chat-messages";

	private final ChatService chatService;
	private final ApplicationEventPublisher events;
	private final Executor executor;

	public ChatPushService(
		ChatService chatService,
		ApplicationEventPublisher events,
		@Qualifier(AsyncConfig.PUSH_EXECUTOR) Executor executor
	) {
		this.chatService = chatService;
		this.events = events;
		this.executor = executor;
	}

	public void notifyNewMessage(Message message) {
		if (message == null || message.getRoomId() == null) {
			return;
		}
		executor.execute(() -> {
			try {
				chatService.getRoomById(message.getRoomId()).ifPresent(room -> push(room, message));
			} catch (Exception e) {
				log.error("Could not push chat message {}", message.getId(), e);
			}
		});
	}

	private void push(ChatRoom room, Message message) {
		String sender = message.getSenderName() != null ? message.getSenderName() : "Rider";
		boolean group = "GROUP".equalsIgnoreCase(room.getType());
		String title = group && room.getName() != null ? sender + " • " + room.getName() : sender;

		Map<String, Object> data = new HashMap<>();
		data.put("type", "CHAT_MESSAGE");
		data.put("roomId", message.getRoomId().toString());
		data.put("senderName", sender);
		if (message.getId() != null) {
			data.put("messageId", message.getId().toString());
		}
		if (message.getSenderId() != null) {
			data.put("senderId", message.getSenderId().toString());
		}
		events.publishEvent(new PushRequested(recipients(room, message.getSenderId()), title,
			ChatService.previewOf(message), data, CHANNEL));
	}

	private List<UUID> recipients(ChatRoom room, UUID senderId) {
		return room.getMemberIds().stream().filter(id -> !id.equals(senderId)).toList();
	}
}
