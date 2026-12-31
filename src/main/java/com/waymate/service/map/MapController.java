package com.waymate.service.map;

import com.waymate.service.common.GeoUtils.BoundingBox;
import com.waymate.service.common.RedisRateLimiterService;
import com.waymate.service.identity.CurrentUserService;
import com.waymate.service.map.PlaceService.Place;
import com.waymate.service.map.PlaceService.PlaceType;
import com.waymate.service.map.PlaceService.Places;
import com.waymate.service.map.RoutingService.RouteRequest;
import com.waymate.service.map.RoutingService.Routes;
import com.waymate.service.map.SharedRouteService.PublishRequest;
import com.waymate.service.map.SharedRouteService.RouteView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/map")
@RequiredArgsConstructor
@Tag(name = "Map", description = "Routes with directions, place search, stops along the way, and routes shared by riders")
public class MapController {

	private final RoutingService routing;
	private final PlaceService places;
	private final SharedRouteService sharedRoutes;
	private final CurrentUserService currentUser;
	private final RedisRateLimiterService rateLimiter;

	@PostMapping("/directions")
	@Operation(summary = "Plan a route", description = "Returns up to 3 routes with turn instructions between 2 to 25 points.")
	public ResponseEntity<Routes> directions(@RequestBody RouteRequest request) {
		limited("map_directions", 30);
		return ResponseEntity.ok(routing.plan(request));
	}

	@GetMapping("/search")
	@Operation(summary = "Search places", description = "Finds places and addresses in Vietnam by name, nearby ones first.")
	public ResponseEntity<List<Place>> search(@RequestParam String q, @RequestParam(required = false) Double lat,
	                                          @RequestParam(required = false) Double lng) {
		limited("map_search", 60);
		return ResponseEntity.ok(places.search(q, lat, lng));
	}

	@GetMapping("/places")
	@Operation(summary = "List stops in an area", description = "Petrol stations, hotels, food, repair shops, hospitals, ATMs and viewpoints.")
	public ResponseEntity<Places> places(@RequestParam double south, @RequestParam double west, @RequestParam double north,
	                                     @RequestParam double east, @RequestParam Set<PlaceType> types) {
		limited("map_places", 60);
		return ResponseEntity.ok(places.inArea(new BoundingBox(south, west, north, east), types));
	}

	@GetMapping("/routes")
	@Operation(summary = "List shared routes", description = "Routes of other riders around a position, the most followed first.")
	public ResponseEntity<List<RouteView>> routes(@RequestParam double lat, @RequestParam double lng,
	                                              @RequestParam(defaultValue = "50") double radius) {
		return ResponseEntity.ok(sharedRoutes.findNear(currentUser.requireUserId(), lat, lng, radius));
	}

	@GetMapping("/routes/mine")
	@Operation(summary = "List your shared routes")
	public ResponseEntity<List<RouteView>> mine() {
		return ResponseEntity.ok(sharedRoutes.findMine(currentUser.requireUserId()));
	}

	@GetMapping("/routes/{routeId}")
	@Operation(summary = "Get a shared route", description = "Includes the full path.")
	public ResponseEntity<RouteView> route(@PathVariable String routeId) {
		return ResponseEntity.ok(sharedRoutes.get(currentUser.requireUserId(), routeId));
	}

	@PostMapping("/routes")
	@Operation(summary = "Share a route", description = "The first and last 300 m are left out to protect the rider's home.")
	public ResponseEntity<RouteView> publish(@RequestBody PublishRequest request) {
		UUID userId = limited("map_publish", 10);
		return ResponseEntity.status(HttpStatus.CREATED).body(sharedRoutes.publish(userId, request));
	}

	@PostMapping("/routes/{routeId}/follow")
	@Operation(summary = "Follow a shared route", description = "Counts the rider once. Returns the number of followers.")
	public ResponseEntity<Map<String, Long>> follow(@PathVariable String routeId) {
		return ResponseEntity.ok(Map.of("followCount", sharedRoutes.follow(currentUser.requireUserId(), routeId)));
	}

	@DeleteMapping("/routes/{routeId}")
	@Operation(summary = "Delete your shared route")
	public ResponseEntity<Void> delete(@PathVariable String routeId) {
		sharedRoutes.delete(currentUser.requireUserId(), routeId);
		return ResponseEntity.noContent().build();
	}

	private UUID limited(String action, int perMinute) {
		UUID userId = currentUser.requireUserId();
		rateLimiter.checkLimit(action, userId.toString(), perMinute, 60);
		return userId;
	}
}
