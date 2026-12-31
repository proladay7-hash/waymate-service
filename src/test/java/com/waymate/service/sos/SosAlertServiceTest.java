package com.waymate.service.sos;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.chat.ChatWebSocketHandler;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.notification.NotificationRequested;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SosAlertServiceTest {

	private final SosRepository sosRepository = mock(SosRepository.class);
	private final RiderDirectory riders = mock(RiderDirectory.class);
	private final ChatWebSocketHandler webSocket = mock(ChatWebSocketHandler.class);
	private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
	private final TransactionTemplate transaction = mock(TransactionTemplate.class);
	private final SosAlertService service = new SosAlertService(sosRepository, riders, webSocket, events, transaction, new ObjectMapper());

	private final UUID senderId = UUID.randomUUID();
	private final Sos sos = Sos.builder().id(UUID.randomUUID()).name("Flat Tire").location("Prenn Pass, Da Lat")
		.latitude(11.9404).longitude(108.4583).userId(senderId).status("PENDING").createdAt(Instant.now())
		.user(User.builder().id(senderId).name("Lan").build()).build();

	SosAlertServiceTest() {
		doAnswer(call -> {
			TransactionOperations.withoutTransaction().executeWithoutResult(call.getArgument(0));
			return null;
		}).when(transaction).executeWithoutResult(any());
		when(sosRepository.findByIdForUpdate(sos.getId())).thenReturn(Optional.of(sos));
	}

	@Test
	@DisplayName("riders within 10 km and riders without a position are alerted")
	void alertsNearbyRiders() {
		User nearby = User.builder().id(UUID.randomUUID()).latitude(11.9500).longitude(108.4600).build();
		User unknown = User.builder().id(UUID.randomUUID()).build();
		// Inside the search rectangle but outside the 10 km circle.
		User corner = User.builder().id(UUID.randomUUID()).latitude(12.025).longitude(108.545).build();
		when(riders.findSosCandidates(eq(senderId), anyDouble(), anyDouble(), anyDouble(), anyDouble()))
			.thenReturn(List.of(nearby, unknown, corner));

		service.onSosCreated(new SosCreated(sos.getId()));

		ArgumentCaptor<Object> sent = ArgumentCaptor.captor();
		verify(events).publishEvent(sent.capture());
		NotificationRequested request = (NotificationRequested) sent.getValue();
		assertTrue(request.isUrgent());
		assertEquals(List.of(nearby.getId(), unknown.getId()), request.recipients().stream().map(NotificationRequested.Recipient::userId).toList());
		assertTrue(request.recipients().get(0).content().contains("approx. 1.1 km away"));
		assertTrue(request.recipients().get(1).content().contains("distance unknown"));
		verify(webSocket).broadcastSosAlert(argThat(details -> "Lan".equals(details.get("senderName"))), eq(List.of(nearby.getId(), unknown.getId())));
		assertNotNull(sos.getAlertedAt());
	}

	@Test
	@DisplayName("an SOS that was already announced is not announced again")
	void onlyOnce() {
		sos.setAlertedAt(Instant.now());
		service.onSosCreated(new SosCreated(sos.getId()));
		verifyNoInteractions(events, webSocket, riders);
	}

	@Test
	@DisplayName("a missed alert is made up for")
	void retries() {
		when(sosRepository.findNotAlerted(any(), any())).thenReturn(List.of(sos.getId()));
		service.retryMissedAlerts();
		verify(webSocket).broadcastSosAlert(any(), eq(List.of()));
	}
}
