package com.waymate.service.notification;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Phones should show something that is not kept as a notification, such as a chat message.
 *
 * @param channel Android channel: {@code chat-messages}, {@code social-alerts} or {@code emergency-sos}
 */
public record PushRequested(List<UUID> userIds, String title, String body, Map<String, Object> data, String channel) {
}
