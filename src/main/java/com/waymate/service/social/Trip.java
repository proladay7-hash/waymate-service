package com.waymate.service.social;

import com.waymate.service.common.BaseModel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * Trip entity.
 * Represents an adventure motorcycle or road-trip route with waypoints, lodging, pit stops, and telemetry.
 */
@Entity
@Table(name = "trips")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class Trip extends BaseModel {

	@Id
	@Column(name = "id")
	private String id;

	@Column(name = "title")
	private String title;

	@Column(name = "title_vie")
	private String titleVie;

	/** Account that published the trip; null for curated trips and trips created before this field existed. */
	@Column(name = "author_id")
	private UUID authorId;

	@Column(name = "rider_name")
	private String riderName;

	@Column(name = "rider_avatar")
	private String riderAvatar;

	@Column(name = "rider_badge")
	private String riderBadge;

	@Column(name = "rider_badge_vie")
	private String riderBadgeVie;

	@Column(name = "bike_model")
	private String bikeModel;

	@Column(name = "distance_km")
	private Double distanceKm;

	@Column(name = "avg_velocity_kmh")
	private Double avgVelocityKmh;

	@Column(name = "max_velocity_kmh")
	private Double maxVelocityKmh;

	@Column(name = "group_size")
	private String groupSize;

	@Column(name = "duration")
	private String duration;

	@Column(name = "duration_vie")
	private String durationVie;

	@Column(name = "dates")
	private String dates;

	@Column(name = "category")
	@Builder.Default
	private String category = "popular";

	@Column(name = "cover_image")
	private String coverImage;

	@Column(name = "likes_count")
	@Builder.Default
	private Integer likesCount = 0;

	@Column(name = "comments_count")
	@Builder.Default
	private Integer commentsCount = 0;

	@Column(name = "total_cost_vnd")
	private String totalCostVnd;

	@Column(name = "total_cost_usd")
	private String totalCostUsd;

	@Column(name = "description")
	private String description;

	@Column(name = "description_vie")
	private String descriptionVie;

	@Column(name = "google_maps_url")
	private String googleMapsUrl;

	@Column(name = "destination_json")
	private String destinationJson;

	@Column(name = "eat_drink_json")
	private String eatDrinkJson;

	@Column(name = "landmarks_json")
	private String landmarksJson;

	@Column(name = "lodging_json")
	private String lodgingJson;
}
