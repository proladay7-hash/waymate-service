package com.waymate.notification;

import com.waymate.notification.Messages.NotificationRequested;
import com.waymate.notification.Messages.PushRequested;
import com.waymate.notification.PushNotificationService.Channel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Notifications of a rider: stored first, then delivered live to open apps (WebSocket) and to the phone (push).
 *
 * <p>A notification is stored exactly once. Delivery happens after the commit and is not repeated: if the
 * server stops at that moment, the rider finds the notification in the app.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationService {

	private final NotificationRepository notificationRepository;
	private final PushNotificationService pushNotificationService;
	private final LiveDelivery liveDelivery;
	private final ProcessedEvents processedEvents;

	/** @param eventId a message that was handled before is skipped */
	@Transactional
	public void handle(UUID eventId, NotificationRequested event) {
		if (event.recipients() == null || event.title() == null) {
			throw new IllegalArgumentException("A notification needs recipients and a title");
		}
		if (!processedEvents.isNew(eventId)) {
			log.info("Skipped message {}, it was already handled", eventId);
			return;
		}
		create(event.recipients().stream()
			// Nobody needs to hear about their own like, comment or post
			.filter(recipient -> recipient.userId() != null && !recipient.userId().equals(event.senderId()))
			.<Notification>map(recipient -> Notification.builder()
				.userId(recipient.userId())
				.title(event.title())
				.content(recipient.content())
				.type(event.type())
				.senderId(event.senderId())
				.senderName(event.senderName())
				.senderAvatar(event.senderAvatar())
				.referenceId(event.referenceId())
				.metadataJson(recipient.metadataJson())
				.build())
			.toList(), event.pushBody());
	}

	@Transactional
	public void handle(UUID eventId, PushRequested event) {
		if (event.userIds() == null) {
			throw new IllegalArgumentException("A push needs recipients");
		}
		if (processedEvents.isNew(eventId)) {
			afterCommit(() -> pushNotificationService.sendToUsers(event.userIds(), event.title(), event.body(),
				event.data(), Channel.of(event.channel())));
		}
	}

	/** A notification that a rider makes for themselves. */
	@Transactional
	public Notification createOwn(UUID userId, NotificationRequest request) {
		if (userId.equals(request.getSenderId())) {
			return null;
		}
		return create(List.of(Notification.builder()
			.userId(userId)
			.title(request.getTitle())
			.content(request.getContent())
			.type(request.getType() != null ? request.getType() : "SYSTEM")
			.senderId(request.getSenderId())
			.senderName(request.getSenderName())
			.senderAvatar(request.getSenderAvatar())
			.referenceId(request.getReferenceId())
			.metadataJson(request.getMetadataJson())
			.build()), request.getContent()).getFirst();
	}

	/** @param pushBody text for the phone, shared by all; each stored notification keeps its own text */
	private List<Notification> create(List<Notification> notifications, String pushBody) {
		if (notifications.isEmpty()) {
			return notifications;
		}
		List<Notification> saved = notificationRepository.saveAll(notifications);
		log.info("Created {} notifications of type {}", saved.size(), saved.getFirst().getType());
		afterCommit(() -> deliver(saved, pushBody));
		return saved;
	}

	private static void afterCommit(Runnable task) {
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				task.run();
			}
		});
	}

	private void deliver(List<Notification> notifications, String pushBody) {
		for (Notification notification : notifications) {
			liveDelivery.send(notification.getUserId(), Map.of(
				"type", "NOTIFICATION",
				"notification", NotificationResponse.fromNotification(notification)));
		}
		try {
			Notification first = notifications.get(0);
			Map<String, Object> data = new HashMap<>();
			data.put("type", first.getType());
			data.put("referenceId", first.getReferenceId());
			data.put("senderId", first.getSenderId());
			data.put("senderName", first.getSenderName());
			if (notifications.size() == 1) {
				data.put("notificationId", first.getId());
			}
			pushNotificationService.sendToUsers(notifications.stream().map(Notification::getUserId).toList(),
				first.getTitle(), pushBody, data, "SOS".equalsIgnoreCase(first.getType()) ? Channel.SOS : Channel.SOCIAL);
		} catch (Exception e) {
			log.error("Could not queue push for {} notifications", notifications.size(), e);
		}
	}

	/**
	 * Get notifications for a user.
	 */
	public List<NotificationResponse> getUserNotifications(UUID userId) {
		return notificationRepository.findByUserId(userId).stream()
			.map(NotificationResponse::fromNotification)
			.toList();
	}

	/**
	 * Mark a specific notification as read.
	 */
	@Transactional
	public Notification markAsRead(UUID notificationId, UUID userId) {
		Notification n = notificationRepository.findById(notificationId)
			.orElseThrow(() -> new IllegalArgumentException("Notification not found with id: " + notificationId));
		if (!userId.equals(n.getUserId())) {
			throw new AccessDeniedException("This notification belongs to another rider.");
		}
		n.setIsRead(true);
		return notificationRepository.save(n);
	}

	/**
	 * Mark all notifications for a user as read.
	 */
	public void markAllAsRead(UUID userId) {
		notificationRepository.markAllAsRead(userId);
		log.info("Marked all notifications as read for user {}", userId);
	}

	/**
	 * Get count of unread notifications for a user.
	 */
	public long getUnreadCount(UUID userId) {
		return notificationRepository.countUnreadByUserId(userId);
	}
}
