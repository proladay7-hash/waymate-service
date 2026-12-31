package com.waymate.notification;


import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What waymate-service sends through Kafka, as JSON. This is the contract between the two services: fields may
 * be added, but not renamed or removed while an older version of the other side is still running.
 */
public final class Messages {

	/** SOS alerts have a topic of their own, so they never wait behind likes and comments. */
	public static final String URGENT = "waymate.notification.urgent";
	public static final String REQUESTED = "waymate.notification.requested";
	public static final String PUSH = "waymate.push.requested";
	/** Where a message ends that cannot be handled. */
	public static final String FAILED_SUFFIX = "-dlt";
	/** Header with the unique id of a message. Kafka may deliver the same message more than once. */
	public static final String EVENT_ID = "eventId";

	private Messages() {
	}

	/** Store a notification for every recipient and deliver it. */
	public record NotificationRequested(String type, String title, String pushBody, UUID senderId, String senderName,
	                                    String senderAvatar, String referenceId, List<Recipient> recipients) {
	}

	public record Recipient(UUID userId, String content, String metadataJson) {
	}

	/** Only show something on the phones, such as a chat message. */
	public record PushRequested(List<UUID> userIds, String title, String body, Map<String, Object> data, String channel) {
	}
}
