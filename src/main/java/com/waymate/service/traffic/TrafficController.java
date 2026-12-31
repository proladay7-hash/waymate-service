package com.waymate.service.traffic;

import com.waymate.service.common.RedisRateLimiterService;
import com.waymate.service.identity.CurrentUserService;
import com.waymate.service.premium.PremiumService;
import com.waymate.service.traffic.RideSessionService.RideRequest;
import com.waymate.service.traffic.RideSessionService.RideView;
import com.waymate.service.traffic.TrafficAreaService.Area;
import com.waymate.service.traffic.TrafficReportService.ReportView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for live traffic warnings. Every endpoint needs a Bearer token. With
 * {@code waymate.premium.required-for-traffic=true}, live data also needs an active Premium plan (HTTP 402
 * otherwise); a rider's own history stays readable after the plan ends.
 */
@RestController
@RequestMapping("/api/v1/traffic")
@RequiredArgsConstructor
@Tag(name = "Live traffic warnings", description = "Speed limits, traffic lights, signs, cameras, community reports and ride history in Vietnam")
public class TrafficController {

	private static final int AREA_REQUESTS_PER_MINUTE = 40;

	private final TrafficAreaService areaService;
	private final TrafficReportService reportService;
	private final RideSessionService rideService;
	private final PremiumService premiumService;
	private final CurrentUserService currentUserService;
	private final RedisRateLimiterService rateLimiter;

	public record CreateReportRequest(TrafficReport.Type type, Double lat, Double lng) {
	}

	public record VoteRequest(boolean stillThere) {
	}

	@GetMapping("/area")
	@Operation(summary = "Get warnings around a position", description = "Returns roads with speed limits, warning points and community reports.")
	public ResponseEntity<Area> getArea(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@RequestParam double lat,
		@RequestParam double lng,
		@RequestParam(defaultValue = "1.5") double radius,
		@RequestParam(defaultValue = "MOTORCYCLE") VehicleType vehicle
	) {
		UUID userId = requireTrafficUser(authorization);
		rateLimiter.checkLimit("traffic_area", userId.toString(), AREA_REQUESTS_PER_MINUTE, 60);
		return ResponseEntity.ok(areaService.getArea(userId, lat, lng, radius, vehicle));
	}

	@PostMapping("/reports")
	@Operation(summary = "Report an incident", description = "Shares an accident, flood, roadwork, camera or other hazard with riders nearby.")
	public ResponseEntity<ReportView> createReport(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@RequestBody CreateReportRequest request
	) {
		UUID userId = requireTrafficUser(authorization);
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(reportService.create(userId, request.type(), request.lat(), request.lng()));
	}

	@PostMapping("/reports/{reportId}/vote")
	@Operation(summary = "Vote on a report", description = "Confirms that an incident is still there, or votes for removing it.")
	public ResponseEntity<ReportView> vote(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@PathVariable UUID reportId,
		@RequestBody VoteRequest request
	) {
		return ResponseEntity.ok(reportService.vote(requireTrafficUser(authorization), reportId, request.stillThere()));
	}

	@PostMapping("/rides")
	@Operation(summary = "Save a ride", description = "Stores a finished ride with its statistics and path. Needs access at the time of the ride.")
	public ResponseEntity<RideView> saveRide(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@RequestBody RideRequest request
	) {
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(rideService.save(currentUserService.requireUserId(authorization), request));
	}

	@GetMapping("/rides")
	@Operation(summary = "List rides", description = "Returns the caller's last 100 rides without their paths.")
	public ResponseEntity<List<RideView>> listRides(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
	) {
		return ResponseEntity.ok(rideService.list(currentUserService.requireUserId(authorization)));
	}

	@GetMapping("/rides/{rideId}")
	@Operation(summary = "Get a ride", description = "Returns one of the caller's rides including its path.")
	public ResponseEntity<RideView> getRide(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@PathVariable String rideId
	) {
		return ResponseEntity.ok(rideService.get(currentUserService.requireUserId(authorization), rideId));
	}

	@DeleteMapping("/rides/{rideId}")
	@Operation(summary = "Delete a ride", description = "Permanently deletes one of the caller's rides.")
	public ResponseEntity<Void> deleteRide(
		@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
		@PathVariable String rideId
	) {
		rideService.delete(currentUserService.requireUserId(authorization), rideId);
		return ResponseEntity.noContent().build();
	}

	private UUID requireTrafficUser(String authorization) {
		UUID userId = currentUserService.requireUserId(authorization);
		premiumService.requireAccess(userId);
		return userId;
	}
}
