package com.waymate.service.map;

import com.waymate.service.traffic.VehicleType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A road that a rider rode or planned and shared, so that others can follow it. */
@Entity
@Table(name = "shared_routes")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SharedRoute {

	@Id
	@Column(name = "id")
	private String id;

	/** Only tells new routes from saved ones. */
	@Version
	private Long version;

	@Column(name = "author_id")
	private UUID authorId;

	@Column(name = "author_name")
	private String authorName;

	@Column(name = "author_avatar")
	private String authorAvatar;

	@Column(name = "name")
	private String name;

	@Column(name = "description")
	private String description;

	@Enumerated(EnumType.STRING)
	@Column(name = "vehicle")
	private VehicleType vehicle;

	@Column(name = "distance_meters")
	private double distanceMeters;

	/** Encoded polyline, precision 5. */
	@Column(name = "path")
	private String path;

	/** The same path with at most {@value SharedRouteService#PREVIEW_POINTS} points, for lists. */
	@Column(name = "preview")
	private String preview;

	@Column(name = "south")
	private double south;

	@Column(name = "west")
	private double west;

	@Column(name = "north")
	private double north;

	@Column(name = "east")
	private double east;

	/** Number of different riders who followed the route. */
	@Column(name = "follow_count")
	private long followCount;

	@Column(name = "created_at")
	private Instant createdAt;
}
