package com.waymate.service.garage;

import com.waymate.service.identity.CurrentUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST Controller for WayMate 3D Vehicle Custom Studio, Virtual Shop (155 gears),
 * and Saved Customization Drafts.
 */
@RestController
@RequestMapping("/api/v1/custom-garage")
@RequiredArgsConstructor
@Tag(name = "3D Custom Garage & Virtual Shop", description = "Endpoints for 100+ virtual shop upgrade gears, and 3D custom vehicle drafts")
public class CustomGarageController {

	private final CustomGarageService customGarageService;
	private final CurrentUserService currentUser;

	/**
	 * Get all Virtual Shop upgrade gears (155 items) with optional category, vehicleType, and search filters.
	 */
	@GetMapping("/shop-gears")
	@Operation(summary = "Get Virtual Shop Upgrade Gears", description = "Returns 155 virtual shop upgrades (Exhausts, Color Wraps, Mirrors, Plate Holders, Tires, Brakes, Suspension, Wheels, Aero, ECU).")
	public ResponseEntity<List<ShopGear>> getShopGears(
		@RequestParam(value = "category", required = false) String category,
		@RequestParam(value = "vehicleType", required = false) String vehicleType,
		@RequestParam(value = "search", required = false) String search
	) {
		return ResponseEntity.ok(customGarageService.getShopGears(category, vehicleType, search));
	}

	/**
	 * Get all saved 3D vehicle upgrade drafts for a user.
	 */
	@GetMapping("/drafts")
	@Operation(summary = "Get User Vehicle Upgrade Drafts", description = "Fetches all saved 3D custom vehicle upgrade drafts for a user.")
	public ResponseEntity<List<VehicleCustomDraft>> getUserDrafts() {
		return ResponseEntity.ok(customGarageService.getUserDrafts(currentUser.requireUserId()));
	}

	/**
	 * Save a new 3D vehicle upgrade draft.
	 */
	@PostMapping("/drafts")
	@Operation(summary = "Save Vehicle Upgrade Draft", description = "Persists a user's 3D custom vehicle upgrade draft.")
	public ResponseEntity<VehicleCustomDraft> createDraft(@RequestBody VehicleCustomDraft draft) {
		VehicleCustomDraft saved = customGarageService.saveDraft(currentUser.requireUserId(), null, draft);
		return ResponseEntity.status(HttpStatus.CREATED).body(saved);
	}

	/**
	 * Update an existing 3D vehicle upgrade draft.
	 */
	@PutMapping("/drafts/{draftId}")
	@Operation(summary = "Update Vehicle Upgrade Draft", description = "Updates an existing 3D custom vehicle upgrade draft.")
	public ResponseEntity<VehicleCustomDraft> updateDraft(
		@PathVariable("draftId") UUID draftId,
		@RequestBody VehicleCustomDraft draft
	) {
		VehicleCustomDraft saved = customGarageService.saveDraft(currentUser.requireUserId(), draftId, draft);
		return ResponseEntity.ok(saved);
	}

	/**
	 * Delete a saved 3D vehicle upgrade draft.
	 */
	@DeleteMapping("/drafts/{draftId}")
	@Operation(summary = "Delete Vehicle Upgrade Draft", description = "Deletes a saved 3D custom vehicle upgrade draft.")
	public ResponseEntity<Map<String, Object>> deleteDraft(@PathVariable("draftId") UUID draftId) {
		customGarageService.deleteDraft(currentUser.requireUserId(), draftId);
		return ResponseEntity.ok(Map.of("success", true, "deletedId", draftId.toString()));
	}

	/** Light 3D models, made by scripts/build-3d-models.mjs in waymate-client. A changed model gets a new file name. */
	@GetMapping("/models/{fileName:[a-z0-9-]+\\.glb}")
	@Operation(summary = "Get 3D vehicle model (GLB)")
	public ResponseEntity<Resource> getModelFile(@PathVariable("fileName") String fileName) {
		Resource model = new ClassPathResource("static/models/" + fileName);
		if (!model.exists()) {
			return ResponseEntity.notFound().build();
		}
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType("model/gltf-binary"))
			.cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic().immutable())
			.body(model);
	}
}
