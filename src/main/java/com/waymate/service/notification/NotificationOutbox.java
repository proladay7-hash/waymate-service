package com.waymate.service.notification;

import com.waymate.service.notification.NotificationRequested.Recipient;
import com.waymate.service.outbox.Outbox;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hands notifications over to notification-service. The rest of the server only publishes events and does not
 * know that another service handles them.
 *
 * <p>Runs in the transaction of the publisher, or in its own when there is none.
 */
@Component
@RequiredArgsConstructor
public class NotificationOutbox {

	/** Keeps a message far below the 1 MB that Kafka accepts. */
	private static final int MAX_RECIPIENTS = 200;

	private final Outbox outbox;

	@EventListener
	@Transactional
	public void on(NotificationRequested event) {
		List<Recipient> recipients = event.recipients().stream()
			.filter(r -> r.userId() != null && !r.userId().equals(event.senderId()))
			.toList();
		for (int from = 0; from < recipients.size(); from += MAX_RECIPIENTS) {
			List<Recipient> part = recipients.subList(from, Math.min(from + MAX_RECIPIENTS, recipients.size()));
			outbox.add(event.isUrgent() ? Topics.NOTIFICATION_URGENT : Topics.NOTIFICATION_REQUESTED,
				part.getFirst().userId().toString(),
				new NotificationRequested(event.type(), event.title(), event.pushBody(), event.senderId(),
					event.senderName(), event.senderAvatar(), event.referenceId(), part));
		}
	}

	@EventListener
	@Transactional
	public void on(PushRequested event) {
		if (!event.userIds().isEmpty()) {
			// Messages of one chat room stay in order.
			Object room = event.data().get("roomId");
			outbox.add(Topics.PUSH_REQUESTED, room != null ? room.toString() : event.userIds().getFirst().toString(), event);
		}
	}
}
