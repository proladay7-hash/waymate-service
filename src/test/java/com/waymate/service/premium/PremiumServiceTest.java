package com.waymate.service.premium;

import com.waymate.service.common.PremiumRequiredException;
import com.waymate.service.common.UnauthorizedException;
import com.waymate.service.notification.NotificationRequested;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PremiumServiceTest {

	private static final String CODE = "WMABCD2345";

	private final PremiumMembershipRepository memberships = mock(PremiumMembershipRepository.class);
	private final SubscriptionOrderRepository orders = mock(SubscriptionOrderRepository.class);
	private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
	private final PremiumProperties properties = new PremiumProperties();
	private final PremiumService service = new PremiumService(memberships, orders, properties, events);
	private final UUID userId = UUID.randomUUID();
	private SubscriptionOrder order;

	@BeforeEach
	void setUp() {
		properties.setRequiredForTraffic(true);
		order = SubscriptionOrder.builder().code(CODE).userId(userId).planId("MONTHLY").amount(29_000).days(30)
			.status(SubscriptionOrder.PENDING).expiresAt(Instant.now().plusSeconds(600)).build();
		when(orders.findById(CODE)).thenReturn(Optional.of(order));
		when(orders.findByCodeForUpdate(CODE)).thenReturn(Optional.of(order));
	}

	@Test
	@DisplayName("the feature is locked without a plan and after it ended")
	void requirePremium() {
		assertThrows(PremiumRequiredException.class, () -> service.requireAccess(userId));

		PremiumMembership membership = new PremiumMembership(userId, "MONTHLY", Instant.now().minusSeconds(1));
		when(memberships.findById(userId)).thenReturn(Optional.of(membership));
		assertThrows(PremiumRequiredException.class, () -> service.requireAccess(userId));

		membership.setPremiumUntil(Instant.now().plusSeconds(60));
		assertDoesNotThrow(() -> service.requireAccess(userId));
	}

	@Test
	@DisplayName("while the feature is free, everyone may use it and nobody can be charged")
	void freeForEveryone() {
		properties.setRequiredForTraffic(false);
		assertDoesNotThrow(() -> service.requireAccess(userId));
		assertTrue(service.hadTrafficAccessAt(userId, Instant.now()));
		assertEquals(false, service.getStatus(userId).required());
		properties.setDevMode(true);
		assertThrows(IllegalArgumentException.class, () -> service.createOrder(userId, "MONTHLY"));
	}

	@Test
	@DisplayName("a matching transfer activates the order once, even inside other text")
	void transferActivates() {
		service.handleIncomingTransfer("tx-1", 29_000, "MBVCB.123 wmabcd2345 chuyen tien");
		service.handleIncomingTransfer("tx-1", 29_000, CODE); // The bank reports the same transfer again.

		verify(memberships).extend(userId, "MONTHLY", 30);
		assertEquals(SubscriptionOrder.PAID, order.getStatus());
		assertEquals("tx-1", order.getTransactionId());
		verify(events).publishEvent(any(NotificationRequested.class));
	}

	@Test
	@DisplayName("too little money, no code or a second payment activates nothing")
	void transferIgnored() {
		service.handleIncomingTransfer("tx-1", 28_999, CODE);
		service.handleIncomingTransfer("tx-2", 29_000, "tien an trua");
		order.setStatus(SubscriptionOrder.PAID);
		order.setTransactionId("tx-0");
		service.handleIncomingTransfer("tx-3", 29_000, CODE);
		verify(memberships, never()).extend(any(), any(), anyInt());
	}

	@Test
	@DisplayName("orders need a bank account, and test payments need dev mode")
	void configurationGuards() {
		assertThrows(IllegalArgumentException.class, () -> service.createOrder(userId, "MONTHLY"));
		assertThrows(IllegalArgumentException.class, () -> service.confirmForTesting(userId, CODE));
		verify(memberships, never()).extend(any(), any(), anyInt());
	}

	@Test
	@DisplayName("an order shows a VietQR code with amount and order code, only to its owner")
	void orderView() {
		properties.getBank().setCode("MBBank");
		properties.getBank().setAccountNumber("0123456789");
		assertEquals("https://img.vietqr.io/image/MBBank-0123456789-compact2.png?amount=29000&addInfo=" + CODE + "&accountName=",
			service.getOrder(userId, CODE).qrImageUrl());
		assertThrows(IllegalArgumentException.class, () -> service.getOrder(UUID.randomUUID(), CODE));
	}

	@Test
	@DisplayName("webhooks need a valid, recent signature or the API key")
	void webhookVerification() {
		SepayWebhookVerifier verifier = new SepayWebhookVerifier(properties);
		assertThrows(UnauthorizedException.class, () -> verifier.verify("{}", "Apikey ", null, null));

		properties.getSepay().setApiKey("key");
		assertDoesNotThrow(() -> verifier.verify("{}", "Apikey key", null, null));
		assertThrows(UnauthorizedException.class, () -> verifier.verify("{}", "Apikey other", null, null));

		properties.getSepay().setWebhookSecret("secret");
		String now = String.valueOf(Instant.now().getEpochSecond());
		String old = String.valueOf(Instant.now().getEpochSecond() - 1000);
		String signature = "sha256=" + SepayWebhookVerifier.hmac("secret", now + ".{}");
		assertDoesNotThrow(() -> verifier.verify("{}", null, signature, now));
		assertThrows(UnauthorizedException.class, () -> verifier.verify("{\"a\":1}", null, signature, now));
		assertThrows(UnauthorizedException.class, () -> verifier.verify("{}", "Apikey key", null, null));
		assertThrows(UnauthorizedException.class,
			() -> verifier.verify("{}", null, "sha256=" + SepayWebhookVerifier.hmac("secret", old + ".{}"), old));
		assertTrue(signature.length() > 60);
	}
}
