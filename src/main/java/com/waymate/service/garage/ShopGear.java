package com.waymate.service.garage;

import com.waymate.service.common.BaseModel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * ShopGear entity.
 * Represents a virtual aftermarket upgrade part in the WayMate 3D Custom Garage Virtual Shop
 * (e.g. Akrapovic, Austin Racing, Yoshimura exhausts, Brembo brakes, Ohlins suspension, tires, mirrors, etc.).
 */
@Entity
@Table(name = "shop_gears")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class ShopGear extends BaseModel {

	@Id
	@Column(name = "id")
	private String id;

	@Column(name = "name")
	private String name;

	@Column(name = "brand")
	private String brand;

	/**
	 * Category:
	 * EXHAUST, COLOR_WRAP, MIRROR, PLATE_HOLDER, TIRES, BRAKES,
	 * SUSPENSION, WHEELS, WINDSHIELD, BODY_AERO, ECU_FILTER, LIGHTING
	 */
	@Column(name = "category")
	private String category;

	/**
	 * Vehicle compatibility type: BIKE, CAR, or ALL
	 */
	@Column(name = "vehicle_type")
	@Builder.Default
	private String vehicleType = "BIKE";

	@Column(name = "compatible_models")
	private String compatibleModels;

	@Column(name = "price_vnd")
	private Long priceVnd;

	@Column(name = "hp_gain")
	@Builder.Default
	private Double hpGain = 0.0;

	@Column(name = "torque_gain")
	@Builder.Default
	private Double torqueGain = 0.0;

	@Column(name = "weight_delta_kg")
	@Builder.Default
	private Double weightDeltaKg = 0.0;

	@Column(name = "sound_db")
	@Builder.Default
	private Integer soundDb = 95;

	@Column(name = "sound_profile")
	private String soundProfile;

	@Column(name = "color_hex")
	private String colorHex;

	@Column(name = "rarity")
	@Builder.Default
	private String rarity = "PRO";

	@Column(name = "description")
	private String description;

	@Column(name = "description_vie")
	private String descriptionVie;
}

