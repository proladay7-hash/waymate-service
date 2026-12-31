package com.waymate.notification;

import com.waymate.notification.Messages.NotificationRequested;
import com.waymate.notification.Messages.PushRequested;
import com.waymate.notification.Messages.Recipient;
import com.waymate.notification.PushNotificationService.Channel;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NotificationServiceTest {

	private final NotificationRepository repository = mock(NotificationRepository.class);
	private final PushNotificationService push = mock(PushNotificationService.class);
	private final LiveDelivery live = mock(LiveDelivery.class);
	private final ProcessedEvents processed = mock(ProcessedEvents.class);
	private final NotificationService service = new NotificationService(repository, push, live, processed);

	private final UUID rider = UUID.randomUUID();
	private final UUID sender = UUID.randomUUID();

	@BeforeEach
	void begin() {
		TransactionSynchronizationManager.initSynchronization();
		when(repository.saveAll(any())).thenAnswer(call -> call.getArgument(0));
		when(processed.isNew(any())).thenReturn(true);
	}

	@AfterEach
	void end() {
		TransactionSynchronizationManager.clearSynchronization();
	}

	private static void commit() {
		TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
	}

	private NotificationRequested event(String type, Recipient... recipients) {
		return new NotificationRequested(type, "Title", "On the phone", sender, "Lan", null, "ref-1", List.of(recipients));
	}

	@Test
	@DisplayName("a notification is stored, and delivered only after the commit")
	void storesThenDelivers() {
		service.handle(UUID.randomUUID(), event("POST_LIKE", new Recipient(rider, "In the app", null)));

		ArgumentCaptor<List<Notification>> saved = ArgumentCaptor.captor();
		verify(repository).saveAll(saved.capture());
		assertEquals("In the app", saved.getValue().getFirst().getContent());
		verifyNoInteractions(push, live);

		commit();
		verify(live).send(eq(rider), anyMap());
		verify(push).sendToUsers(eq(List.of(rider)), eq("Title"), eq("On the phone"), anyMap(), eq(Channel.SOCIAL));
	}

	@Test
	@DisplayName("an SOS uses the alarm channel")
	void sos() {
		service.handle(UUID.randomUUID(), event("SOS", new Recipient(rider, "Help", "{}")));
		commit();
		verify(push).sendToUsers(any(), any(), any(), anyMap(), eq(Channel.SOS));
	}

	@Test
	@DisplayName("a message that arrives twice is handled once")
	void duplicate() {
		when(processed.isNew(any())).thenReturn(false);
		service.handle(UUID.randomUUID(), event("POST_LIKE", new Recipient(rider, "Text", null)));
		service.handle(UUID.randomUUID(), new PushRequested(List.of(rider), "T", "B", Map.of(), "chat-messages"));
		commit();
		verifyNoInteractions(repository, push, live);
	}

	@Test
	@DisplayName("nobody hears about their own actions")
	void ownAction() {
		service.handle(UUID.randomUUID(), event("POST_LIKE", new Recipient(sender, "Text", null)));
		assertNull(service.createOwn(rider, NotificationRequest.builder().senderId(rider).title("T").build()));
		verifyNoInteractions(repository);
	}

	@Test
	@DisplayName("a chat message is only pushed")
	void chat() {
		service.handle(UUID.randomUUID(), new PushRequested(List.of(rider), "Lan", "Hi", Map.of("roomId", "1"), "chat-messages"));
		commit();
		verify(push).sendToUsers(List.of(rider), "Lan", "Hi", Map.of("roomId", "1"), Channel.CHAT);
		verifyNoInteractions(repository);
	}

	@Test
	@DisplayName("a message without the required fields is refused")
	void incomplete() {
		assertThrows(IllegalArgumentException.class, () -> service.handle(UUID.randomUUID(),
			new NotificationRequested("X", null, null, null, null, null, null, null)));
		assertThrows(IllegalArgumentException.class, () -> service.handle(UUID.randomUUID(), new PushRequested(null, null, null, null, null)));
	}

	@Test
	@DisplayName("only the owner can mark a notification as read")
	void markAsRead() {
		Notification own = Notification.builder().id(UUID.randomUUID()).userId(rider).build();
		when(repository.findById(own.getId())).thenReturn(Optional.of(own));
		when(repository.save(any())).thenAnswer(call -> call.getArgument(0));

		assertThrows(AccessDeniedException.class, () -> service.markAsRead(own.getId(), sender));
		verify(repository, never()).save(any());
		assertTrue(service.markAsRead(own.getId(), rider).isRead());
	}
}
