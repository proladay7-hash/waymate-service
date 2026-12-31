package com.waymate.service.garage;

import com.waymate.service.common.BaseModel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * VehicleCustomDraft entity.
 * Stores a user's saved 3D vehicle customization draft for reference.
 */
@Entity
@Table(name = "vehicle_custom_drafts")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class VehicleCustomDraft extends BaseModel {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id")
	private UUID id;

	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "draft_name")
	private String draftName;

	@Column(name = "vehicle_id")
	private String vehicleId;

	@Column(name = "vehicle_type")
	@Builder.Default
	private String vehicleType = "bike";

	@Column(name = "brand")
	private String brand;

	@Column(name = "model_name")
	private String modelName;

	@Column(name = "body_color_hex")
	@Builder.Default
	private String bodyColorHex = "#0066B1";

	@Column(name = "accent_color_hex")
	@Builder.Default
	private String accentColorHex = "#E20613";

	@Column(name = "rim_color_hex")
	@Builder.Default
	private String rimColorHex = "#D4AF37";

	@Column(name = "exhaust_gear_id")
	private String exhaustGearId;

	@Column(name = "exhaust_name")
	private String exhaustName;

	@Column(name = "exhaust_sound_profile")
	private String exhaustSoundProfile;

	@Column(name = "mirror_removed")
	@Builder.Default
	private Boolean mirrorRemoved = false;

	@Column(name = "plate_removed")
	@Builder.Default
	private Boolean plateRemoved = false;

	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "equipped_gear_ids")
	@Builder.Default
	private List<String> equippedGearIds = new ArrayList<>();

	@Column(name = "equipped_gears_json")
	private String equippedGearsJson;

	@Column(name = "total_cost_vnd")
	@Builder.Default
	private Long totalCostVnd = 0L;

	@Column(name = "total_hp_gain")
	@Builder.Default
	private Double totalHpGain = 0.0;

	@Column(name = "total_weight_delta_kg")
	@Builder.Default
	private Double totalWeightDeltaKg = 0.0;

	@Column(name = "notes")
	private String notes;
}

