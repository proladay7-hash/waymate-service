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

/**
 * Paid period of one user. Kept apart from the account, because payments have their own rules and locks.
 */
@Entity
@Table(name = "premium_memberships")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PremiumMembership {

	@Id
	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "plan_id")
	private String planId;

	@Column(name = "premium_until")
	private Instant premiumUntil;

	public boolean isActive() {
		return premiumUntil != null && premiumUntil.isAfter(Instant.now());
	}
}
