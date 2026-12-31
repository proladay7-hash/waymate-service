package com.waymate.service.map;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.GeoUtils.BoundingBox;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.traffic.VehicleType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Routes that riders share with the community. */
@Service
@RequiredArgsConstructor
@Slf4j
public class SharedRouteService {

	static final int PREVIEW_POINTS = 80;
	private static final int PRECISION = 5;
	private static final int MAX_POINTS = 20_000;
	private static final double MIN_KM = 1;
	/** Cut off both ends, because rides often start and end at home. */
	static final double HIDDEN_KM = 0.3;
	private static final double MAX_SEARCH_KM = 200;

	private final SharedRouteRepository repository;
	private final RiderDirectory riders;

	/** @param path encoded polyline with precision 5 */
	public record PublishRequest(String name, String description, VehicleType vehicle, String path) {
	}

	/** @param path the full path, or a short preview in lists */
	public record RouteView(String id, String authorId, String authorName, String authorAvatar, String name, String description,
	                        VehicleType vehicle, double distanceMeters, String path, long followCount, Instant createdAt, boolean mine) {
	}

	public RouteView publish(UUID userId, PublishRequest request) {
		String name = request.name() == null ? "" : request.name().trim();
		if (name.length() < 3 || name.length() > 80) {
			throw new IllegalArgumentException("The name needs 3 to 80 characters");
		}
		String description = request.description() == null ? null : request.description().trim();
		if (description != null && description.length() > 1000) {
			throw new IllegalArgumentException("The description can have at most 1000 characters");
		}
		if (request.path() == null || request.path().length() > MAX_POINTS * 12) {
			throw new IllegalArgumentException("The route needs a path");
		}
		List<double[]> path = Polyline.decode(request.path(), PRECISION);
		if (path.size() < 2 || path.size() > MAX_POINTS || path.stream().anyMatch(p -> !GeoUtils.isValid(p[0], p[1]))) {
			throw new IllegalArgumentException("The path of this route is not valid");
		}
		path = withoutEnds(path);
		double km = length(path);
		if (km < MIN_KM) {
			throw new IllegalArgumentException("This route is too short to share");
		}
		User author = riders.findById(userId).orElseThrow(() -> new IllegalArgumentException("User not found"));
		SharedRoute route = repository.save(SharedRoute.builder()
			.id(UUID.randomUUID().toString())
			.authorId(userId)
			.authorName(author.getName())
			.authorAvatar(author.getAvatar())
			.name(name)
			.description(description)
			.vehicle(request.vehicle() != null ? request.vehicle() : VehicleType.MOTORCYCLE)
			.distanceMeters(km * 1000)
			.path(Polyline.encode(path, PRECISION))
			.preview(Polyline.encode(preview(path), PRECISION))
			.south(path.stream().mapToDouble(p -> p[0]).min().orElseThrow())
			.north(path.stream().mapToDouble(p -> p[0]).max().orElseThrow())
			.west(path.stream().mapToDouble(p -> p[1]).min().orElseThrow())
			.east(path.stream().mapToDouble(p -> p[1]).max().orElseThrow())
			.createdAt(Instant.now())
			.build());
		log.info("Route {} shared by {} ({} km)", route.getId(), userId, Math.round(km));
		return view(route, userId, true);
	}

	public List<RouteView> findNear(UUID userId, double lat, double lng, double radiusKm) {
		if (!GeoUtils.isValid(lat, lng)) {
			throw new IllegalArgumentException("The position is not valid");
		}
		BoundingBox area = GeoUtils.around(lat, lng, Math.clamp(radiusKm, 1, MAX_SEARCH_KM));
		return repository.findInArea(area.south(), area.west(), area.north(), area.east()).stream()
			.map(route -> view(route, userId, false)).toList();
	}

	public List<RouteView> findMine(UUID userId) {
		return repository.findByAuthor(userId).stream().map(route -> view(route, userId, false)).toList();
	}

	public RouteView get(UUID userId, String routeId) {
		return view(require(routeId), userId, true);
	}

	/**
	 * Counts every rider once, also when the app sends the request twice.
	 *
	 * @return number of riders who followed the route
	 */
	@Transactional
	public long follow(UUID userId, String routeId) {
		SharedRoute route = require(routeId);
		if (route.getAuthorId().equals(userId)) {
			return route.getFollowCount();
		}
		if (repository.addFollow(routeId, userId) == 1) {
			repository.incrementFollowCount(routeId);
		}
		return repository.getFollowCount(routeId);
	}

	@Transactional
	public void delete(UUID userId, String routeId) {
		SharedRoute route = require(routeId);
		if (!route.getAuthorId().equals(userId)) {
			throw new ForbiddenException("This route belongs to another rider.");
		}
		repository.delete(route); // The database deletes the follows with it.
		log.info("Route {} deleted by its author", routeId);
	}

	private SharedRoute require(String routeId) {
		return repository.findById(routeId).orElseThrow(() -> new IllegalArgumentException("Route not found: " + routeId));
	}

	private static RouteView view(SharedRoute route, UUID userId, boolean full) {
		return new RouteView(route.getId(), String.valueOf(route.getAuthorId()), route.getAuthorName(), route.getAuthorAvatar(), route.getName(),
			route.getDescription(), route.getVehicle(), route.getDistanceMeters(), full ? route.getPath() : route.getPreview(),
			route.getFollowCount(), route.getCreatedAt(), userId.equals(route.getAuthorId()));
	}

	static List<double[]> withoutEnds(List<double[]> path) {
		int from = 0;
		int to = path.size() - 1;
		while (from < to && distance(path.getFirst(), path.get(from)) < HIDDEN_KM) {
			from++;
		}
		while (to > from && distance(path.getLast(), path.get(to)) < HIDDEN_KM) {
			to--;
		}
		return path.subList(from, to + 1);
	}

	static List<double[]> preview(List<double[]> path) {
		if (path.size() <= PREVIEW_POINTS) {
			return path;
		}
		List<double[]> points = new ArrayList<>();
		for (int i = 0; i < PREVIEW_POINTS; i++) {
			points.add(path.get((int) Math.round((double) i * (path.size() - 1) / (PREVIEW_POINTS - 1))));
		}
		return points;
	}

	private static double length(List<double[]> path) {
		double km = 0;
		for (int i = 1; i < path.size(); i++) {
			km += distance(path.get(i - 1), path.get(i));
		}
		return km;
	}

	private static double distance(double[] a, double[] b) {
		return GeoUtils.distanceKm(a[0], a[1], b[0], b[1]);
	}
}
