package com.waymate.service.premium;

import com.waymate.service.common.PremiumRequiredException;
import com.waymate.service.notification.NotificationRequested;
import com.waymate.service.premium.PremiumProperties.Plan;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sells and checks the Premium plan that unlocks live traffic warnings.
 *
 * <p>Flow: the app creates an order and shows its VietQR code; the buyer transfers the money with the order
 * code as description; the bank-transfer webhook reports the transaction; the matching order is activated.
 * Only the webhook (or dev mode) can activate a plan. The app cannot, and garage points never count.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PremiumService {

	/** No 0/O or 1/I, because people may type the code by hand. */
	private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
	private static final Pattern ORDER_CODE = Pattern.compile("WM[A-HJ-NP-Z2-9]{8}");

	private final PremiumMembershipRepository membershipRepository;
	private final SubscriptionOrderRepository orderRepository;
	private final PremiumProperties properties;
	private final ApplicationEventPublisher events;
	private final SecureRandom random = new SecureRandom();

	/** @param required false while everything is free, so there is nothing to buy */
	public record Status(boolean premium, String planId, Instant premiumUntil, boolean required) {
	}

	/** Order as shown in the app, including everything needed to pay it. */
	public record OrderView(
		String code, String planId, long amount, String status, Instant expiresAt, String qrImageUrl,
		String bankCode, String accountNumber, String accountName, boolean devMode
	) {
	}

	public Status getStatus(UUID userId) {
		return membershipRepository.findById(userId)
			.map(m -> new Status(m.isActive(), m.getPlanId(), m.getPremiumUntil(), properties.isRequiredForTraffic()))
			.orElse(new Status(false, null, null, properties.isRequiredForTraffic()));
	}

	/** @throws PremiumRequiredException (HTTP 402) when traffic warnings and the 3D garage are paid and the user has no active plan */
	public void requireAccess(UUID userId) {
		if (properties.isRequiredForTraffic() && !getStatus(userId).premium()) {
			throw new PremiumRequiredException("This feature requires WayMate Premium.");
		}
	}

	/** True when the plan covers the given moment, also if it has ended since. */
	public boolean hadTrafficAccessAt(UUID userId, Instant moment) {
		if (!properties.isRequiredForTraffic()) {
			return true;
		}
		Instant until = getStatus(userId).premiumUntil();
		return until != null && until.isAfter(moment);
	}

	/** What can be bought: nothing while everything is free. */
	public List<Plan> getPlans() {
		return properties.isRequiredForTraffic() ? properties.getPlans() : List.of();
	}

	public OrderView createOrder(UUID userId, String planId) {
		if (!properties.isRequiredForTraffic()) {
			throw new IllegalArgumentException("Everything is free at the moment, there is nothing to pay.");
		}
		Plan plan = properties.getPlans().stream()
			.filter(p -> p.id().equalsIgnoreCase(planId))
			.findFirst()
			.orElseThrow(() -> new IllegalArgumentException("Unknown plan: " + planId));
		if (!properties.getBank().isConfigured() && !properties.isDevMode()) {
			log.error("Premium order refused: waymate.premium.bank is not configured");
			throw new IllegalArgumentException("Payments are not available yet. Please try again later.");
		}

		SubscriptionOrder order = orderRepository.save(SubscriptionOrder.builder()
			.code(newCode())
			.userId(userId)
			.planId(plan.id())
			.amount(plan.price())
			.days(plan.days())
			.status(SubscriptionOrder.PENDING)
			.createdAt(Instant.now())
			.expiresAt(Instant.now().plus(Duration.ofMinutes(properties.getOrderTtlMinutes())))
			.build());
		log.info("Created premium order {} ({}) for user {}", order.getCode(), plan.id(), userId);
		return view(order);
	}

	public OrderView getOrder(UUID userId, String code) {
		return view(requireOwner(orderRepository.findById(code), userId, code));
	}

	/** Dev mode only: behaves as if the bank had reported the payment. */
	@Transactional
	public OrderView confirmForTesting(UUID userId, String code) {
		if (!properties.isDevMode()) {
			throw new IllegalArgumentException("Test payments are disabled");
		}
		SubscriptionOrder order = requireOwner(orderRepository.findByCodeForUpdate(code), userId, code);
		activate(order, "DEV");
		return view(order);
	}

	/**
	 * Matches an incoming bank transfer to an order. Safe to call repeatedly with the same transaction: the order
	 * stays locked until it is paid and the membership extended, both in one transaction.
	 *
	 * @param text transfer description, in which banks may add other text around the order code
	 */
	@Transactional
	public void handleIncomingTransfer(String transactionId, long amount, String text) {
		Matcher matcher = ORDER_CODE.matcher(text != null ? text.toUpperCase() : "");
		if (!matcher.find()) {
			log.info("Bank transaction {} has no order code, ignored", transactionId);
			return;
		}
		String code = matcher.group();
		SubscriptionOrder order = orderRepository.findByCodeForUpdate(code).orElse(null);
		if (order == null) {
			log.warn("Bank transaction {} names unknown order {}: needs manual review", transactionId, code);
			return;
		}
		if (amount < order.getAmount()) {
			log.warn("Bank transaction {} paid {} VND of {} VND for order {}: needs manual review",
				transactionId, amount, order.getAmount(), code);
			return;
		}
		if (SubscriptionOrder.PAID.equals(order.getStatus()) && !transactionId.equals(order.getTransactionId())) {
			log.warn("Order {} was paid twice, second transaction is {}: needs a refund", code, transactionId);
			return;
		}
		// An order past its expiry is still honoured: the money has arrived.
		activate(order, transactionId);
	}

	/** The order must be locked by the caller. */
	private void activate(SubscriptionOrder order, String transactionId) {
		if (SubscriptionOrder.PAID.equals(order.getStatus())) {
			log.info("Order {} was already activated", order.getCode());
			return;
		}
		order.setStatus(SubscriptionOrder.PAID);
		order.setPaidAt(Instant.now());
		order.setTransactionId(transactionId);
		orderRepository.save(order);
		membershipRepository.extend(order.getUserId(), order.getPlanId(), order.getDays());
		log.info("Premium activated for user {} by order {} (transaction {})", order.getUserId(), order.getCode(), transactionId);
		events.publishEvent(NotificationRequested.forRider(order.getUserId(), "WayMate Premium is active 🎉",
			"Thank you! Live traffic warnings are now unlocked.", "PREMIUM_ACTIVATED", null, "WayMate", null, order.getCode()));
	}

	private static SubscriptionOrder requireOwner(Optional<SubscriptionOrder> found, UUID userId, String code) {
		return found
			.filter(order -> userId.equals(order.getUserId()))
			.orElseThrow(() -> new IllegalArgumentException("Order not found: " + code));
	}

	private OrderView view(SubscriptionOrder order) {
		PremiumProperties.Bank bank = properties.getBank();
		boolean expired = SubscriptionOrder.PENDING.equals(order.getStatus()) && Instant.now().isAfter(order.getExpiresAt());
		String qr = bank.isConfigured()
			? "https://img.vietqr.io/image/%s-%s-compact2.png?amount=%d&addInfo=%s&accountName=%s".formatted(
				encode(bank.getCode()), encode(bank.getAccountNumber()), order.getAmount(), order.getCode(), encode(bank.getAccountName()))
			: null;
		return new OrderView(order.getCode(), order.getPlanId(), order.getAmount(), expired ? "EXPIRED" : order.getStatus(),
			order.getExpiresAt(), qr, bank.getCode(), bank.getAccountNumber(), bank.getAccountName(), properties.isDevMode());
	}

	private String newCode() {
		StringBuilder code = new StringBuilder("WM");
		for (int i = 0; i < 8; i++) {
			code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
		}
		return code.toString();
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}
}
