package com.waymate.service.traffic;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One recorded ride. The id comes from the phone, so sending the same ride twice stores it once. */
@Entity
@Table(name = "ride_sessions")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RideSession {

	@Id
	@Column(name = "id")
	private String id;

	@Column(name = "user_id")
	private UUID userId;

	@Enumerated(EnumType.STRING)
	@Column(name = "vehicle")
	private VehicleType vehicle;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "ended_at")
	private Instant endedAt;

	@Column(name = "distance_meters")
	private double distanceMeters;

	@Column(name = "max_speed_kmh")
	private double maxSpeedKmh;

	@Column(name = "overspeed_count")
	private int overspeedCount;

	/** JSON array of [lat, lng] pairs. */
	@Column(name = "path_json")
	private String pathJson;
}
