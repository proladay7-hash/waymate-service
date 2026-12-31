package com.waymate.service.notification;

import java.util.List;
import java.util.UUID;

/**
 * Riders should hear about something. Publish it inside the transaction of the change itself: the notification
 * is made after the commit, and not at all when the change is rolled back. notification-service stores it and
 * delivers it to open apps and phones.
 *
 * @param senderId who did it, or {@code null} for WayMate itself. The sender is never notified.
 * @param referenceId what it is about, for example a post id
 * @param pushBody text for the phone, shared by all recipients
 */
public record NotificationRequested(String type, String title, String pushBody, UUID senderId, String senderName,
                                    String senderAvatar, String referenceId, List<Recipient> recipients) {

	/** @param metadataJson details for the app that depend on the recipient, or {@code null} */
	public record Recipient(UUID userId, String content, String metadataJson) {
	}

	/** Riders in danger must not wait behind likes and comments. */
	public boolean isUrgent() {
		return "SOS".equals(type);
	}

	public static NotificationRequested forRider(UUID recipientId, String title, String content, String type,
	                                             UUID senderId, String senderName, String senderAvatar, String referenceId) {
		return new NotificationRequested(type, title, content, senderId, senderName, senderAvatar, referenceId,
			List.of(new Recipient(recipientId, content, null)));
	}
}
