package com.waymate.service.traffic;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Something a rider saw on the road. It disappears by itself unless other riders confirm it. */
@Entity
@Table(name = "traffic_reports")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrafficReport {

	/** Report types with the time after which an unconfirmed report is considered outdated. */
	public enum Type {
		ACCIDENT(Duration.ofHours(1)),
		TRAFFIC_JAM(Duration.ofMinutes(30)),
		FLOOD(Duration.ofHours(3)),
		HAZARD(Duration.ofHours(3)),
		BROKEN_SIGNAL(Duration.ofHours(6)),
		ROADWORK(Duration.ofDays(1)),
		SPEED_CAMERA(Duration.ofDays(30));

		private final Duration lifetime;

		Type(Duration lifetime) {
			this.lifetime = lifetime;
		}

		public Duration lifetime() {
			return lifetime;
		}
	}

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Enumerated(EnumType.STRING)
	@Column(name = "type")
	private Type type;

	@Column(name = "latitude")
	private double latitude;

	@Column(name = "longitude")
	private double longitude;

	@Column(name = "reporter_id")
	private UUID reporterId;

	@Column(name = "confirmations")
	private int confirmations;

	@Column(name = "denials")
	private int denials;

	/** Everyone who voted, so that each rider counts once. */
	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "traffic_report_votes", joinColumns = @JoinColumn(name = "report_id"))
	@Column(name = "user_id")
	@Builder.Default
	private Set<UUID> voterIds = new HashSet<>();

	@Column(name = "created_at")
	private Instant createdAt;

	@Column(name = "expires_at")
	private Instant expiresAt;
}
