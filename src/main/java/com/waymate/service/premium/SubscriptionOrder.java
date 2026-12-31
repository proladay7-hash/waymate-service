package com.waymate.service.premium;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A request to buy Premium. The code is what the buyer writes in the bank transfer. */
@Entity
@Table(name = "subscription_orders")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubscriptionOrder {

	public static final String PENDING = "PENDING";
	public static final String PAID = "PAID";

	@Id
	@Column(name = "code")
	private String code;

	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "plan_id")
	private String planId;

	/** Price and duration are copied from the plan, so later price changes do not affect open orders. */
	@Column(name = "amount")
	private long amount;

	@Column(name = "days")
	private int days;

	@Column(name = "status")
	private String status;

	@Column(name = "created_at")
	private Instant createdAt;

	@Column(name = "expires_at")
	private Instant expiresAt;

	@Column(name = "paid_at")
	private Instant paidAt;

	/** Bank transaction that paid the order, kept for reconciliation and refunds. */
	@Column(name = "transaction_id")
	private String transactionId;
}
