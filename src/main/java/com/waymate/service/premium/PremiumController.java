package com.waymate.service.premium;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.identity.CurrentUserService;
import com.waymate.service.premium.PremiumProperties.Plan;
import com.waymate.service.premium.PremiumService.OrderView;
import com.waymate.service.premium.PremiumService.Status;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for the paid plan: plans, orders and the bank-transfer webhook.
 */
@RestController
@RequestMapping("/api/v1/premium")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Premium", description = "Paid plan that unlocks live traffic warnings")
public class PremiumController {

	private final PremiumService premiumService;
	private final CurrentUserService currentUserService;
	private final SepayWebhookVerifier webhookVerifier;
	private final ObjectMapper objectMapper;

	public record CreateOrderRequest(String planId) {
	}

	@GetMapping("/plans")
	@Operation(summary = "List plans", description = "Returns the purchasable Premium plans with prices in VND.")
	public ResponseEntity<List<Plan>> getPlans() {
		return ResponseEntity.ok(premiumService.getPlans());
	}

	@GetMapping("/status")
	@Operation(summary = "Get Premium status", description = "Tells whether the signed-in user has an active plan. Requires a Bearer token.")
	public ResponseEntity<Status> getStatus(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
		return ResponseEntity.ok(premiumService.getStatus(currentUserService.requireUserId(authorization)));
	}

	@PostMapping("/orders")
	@Operation(summary = "Create order", description = "Creates an order and returns its VietQR code. Requires a Bearer token.")
	public ResponseEntity<OrderView> createOrder(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@RequestBody CreateOrderRequest request
	) {
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(premiumService.createOrder(currentUserService.requireUserId(authorization), request.planId()));
	}

	@GetMapping("/orders/{code}")
	@Operation(summary = "Get order", description = "Returns the payment state of one of the caller's orders. Requires a Bearer token.")
	public ResponseEntity<OrderView> getOrder(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@PathVariable String code
	) {
		return ResponseEntity.ok(premiumService.getOrder(currentUserService.requireUserId(authorization), code));
	}

	@PostMapping("/orders/{code}/dev-confirm")
	@Operation(summary = "Simulate payment", description = "Development only: works when waymate.premium.dev-mode is true.")
	public ResponseEntity<OrderView> confirmForTesting(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@PathVariable String code
	) {
		return ResponseEntity.ok(premiumService.confirmForTesting(currentUserService.requireUserId(authorization), code));
	}

	/**
	 * Called by SePay for every bank transaction. The raw body is needed because the signature covers its
	 * exact bytes. SePay expects {@code {"success": true}} and retries otherwise.
	 */
	@PostMapping("/webhook/sepay")
	@Operation(summary = "SePay webhook", description = "Receives bank transactions. Requires a valid SePay signature.")
	public ResponseEntity<Map<String, Object>> handleSepayWebhook(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@RequestHeader(value = "X-SePay-Signature", required = false) String signature,
		@RequestHeader(value = "X-SePay-Timestamp", required = false) String timestamp,
		@RequestBody String rawBody
	) {
		webhookVerifier.verify(rawBody, authorization, signature, timestamp);
		JsonNode transaction;
		try {
			transaction = objectMapper.readTree(rawBody);
		} catch (JsonProcessingException e) {
			throw new IllegalArgumentException("Webhook body is not valid JSON");
		}
		if ("in".equalsIgnoreCase(transaction.path("transferType").asText())) {
			premiumService.handleIncomingTransfer(
				transaction.path("id").asText(),
				transaction.path("transferAmount").asLong(),
				transaction.path("code").asText("") + " " + transaction.path("content").asText("")
			);
		}
		return ResponseEntity.ok(Map.of("success", true));
	}
}
