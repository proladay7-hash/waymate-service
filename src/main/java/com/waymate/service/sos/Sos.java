package com.waymate.service.sos;

import com.waymate.service.common.BaseModel;
import com.waymate.service.identity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * SOS entity.
 * Represents emergency assistance requests from riders with bike issues.
 */
@Entity
@Table(name = "sos_requests")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class Sos extends BaseModel {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Column(name = "name")
	private String name; // Issue name / title (e.g., "Flat Tyre / Thủng lốp", "Engine Breakdown / Chết máy")

	@Column(name = "location")
	private String location; // Address / landmark text description

	@Column(name = "latitude")
	private Double latitude;

	@Column(name = "longitude")
	private Double longitude;

	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "description")
	private String description;

	@Column(name = "phone_number")
	private String phoneNumber;

	@Column(name = "bike_info")
	private String bikeInfo; // e.g. "Honda CB500X • 59-X1 123.45"

	@Column(name = "status")
	@Builder.Default
	private String status = "PENDING"; // PENDING, HELPING, RESOLVED, CANCELLED

	/** When riders nearby were alerted, or {@code null} while that still has to happen. */
	@Column(name = "alerted_at")
	private Instant alertedAt;

	/** The same column as {@link #userId}, which is the one that is written. */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "user_id", insertable = false, updatable = false)
	@ToString.Exclude
	private User user;
}
