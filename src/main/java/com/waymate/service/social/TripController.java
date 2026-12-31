package com.waymate.service.social;

import com.waymate.service.identity.CurrentUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for curated adventure trips, scenic pass guides, and community routes.
 */
@RestController
@RequestMapping("/api/v1/trips")
@RequiredArgsConstructor
@Tag(name = "Adventure Trips", description = "Endpoints for discovering, viewing, and posting curated motorcycle trips and routes")
public class TripController {

	private final TripService tripService;
	private final CurrentUserService currentUserService;

	@GetMapping
	@Operation(summary = "Get all trips", description = "Returns active adventure trips.")
	public ResponseEntity<List<Trip>> getAllTrips() {
		return ResponseEntity.ok(tripService.getAllTrips());
	}

	@GetMapping("/{id}")
	@Operation(summary = "Get trip by ID", description = "Retrieves full waypoint and route details for a specific trip.")
	public ResponseEntity<Trip> getTripById(@PathVariable String id) {
		return tripService.getTripById(id)
			.map(ResponseEntity::ok)
			.orElse(ResponseEntity.notFound().build());
	}

	@PostMapping
	@Operation(summary = "Create trip", description = "Publishes a new adventure trip route.")
	public ResponseEntity<Trip> createTrip(@RequestBody Trip trip) {
		// The owner receives the join requests, so it comes from the token and never from the body
		trip.setAuthorId(currentUserService.requireUserId());
		Trip created = tripService.createTrip(trip);
		return ResponseEntity.status(HttpStatus.CREATED).body(created);
	}

	@PostMapping("/{id}/join")
	@Operation(summary = "Ask to join a trip", description = "Notifies the rider who published the trip.")
	public ResponseEntity<Map<String, String>> requestToJoin(
		@PathVariable String id,
		@RequestHeader(value = "Authorization", required = false) String authorization
	) {
		tripService.requestToJoin(id, currentUserService.requireUserId(authorization));
		return ResponseEntity.ok(Map.of("status", "PENDING"));
	}
}
