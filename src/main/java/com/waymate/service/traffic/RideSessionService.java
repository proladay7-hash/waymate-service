package com.waymate.service.traffic;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.premium.PremiumService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ride history. Only the owner can read or delete a ride, since it shows where they live and work. */
@Service
@RequiredArgsConstructor
@Slf4j
public class RideSessionService {

	private static final int MAX_PATH_POINTS = 5000;

	private final RideSessionRepository repository;
	private final PremiumService premiumService;
	private final ObjectMapper objectMapper;

	public record RideRequest(UUID id, VehicleType vehicle, Instant startedAt, Instant endedAt, double distanceMeters,
	                          double maxSpeedKmh, int overspeedCount, List<double[]> path) {
	}

	/** @param path {@code null} in lists; only the detail endpoint returns it */
	public record RideView(String id, VehicleType vehicle, Instant startedAt, Instant endedAt, double distanceMeters,
	                       double averageSpeedKmh, double maxSpeedKmh, int overspeedCount, List<double[]> path) {
	}

	@Transactional
	public RideView save(UUID userId, RideRequest ride) {
		validate(ride);
		// Judged by the start of the ride: a plan that runs out on the road must not cost the rider the recording.
		if (!premiumService.hadTrafficAccessAt(userId, ride.startedAt())) {
			premiumService.requireAccess(userId);
		}
		repository.findById(ride.id().toString()).ifPresent(existing -> requireOwner(existing, userId));
		RideSession saved = repository.save(RideSession.builder()
			.id(ride.id().toString())
			.userId(userId)
			.vehicle(ride.vehicle() != null ? ride.vehicle() : VehicleType.MOTORCYCLE)
			.startedAt(ride.startedAt())
			.endedAt(ride.endedAt())
			.distanceMeters(ride.distanceMeters())
			.maxSpeedKmh(ride.maxSpeedKmh())
			.overspeedCount(ride.overspeedCount())
			.pathJson(writePath(ride.path()))
			.build());
		log.info("Saved ride {} ({} m)", saved.getId(), Math.round(saved.getDistanceMeters()));
		return view(saved, false);
	}

	public List<RideView> list(UUID userId) {
		return repository.findRecent(userId).stream().map(ride -> view(ride, false)).toList();
	}

	public RideView get(UUID userId, String rideId) {
		return view(requireOwn(userId, rideId), true);
	}

	@Transactional
	public void delete(UUID userId, String rideId) {
		repository.deleteById(requireOwn(userId, rideId).getId());
		log.info("Deleted ride {}", rideId);
	}

	private static void validate(RideRequest ride) {
		if (ride == null || ride.id() == null || ride.startedAt() == null || ride.endedAt() == null) {
			throw new IllegalArgumentException("id, startedAt and endedAt are required");
		}
		if (ride.endedAt().isBefore(ride.startedAt())
			|| Duration.between(ride.startedAt(), ride.endedAt()).compareTo(Duration.ofDays(2)) > 0) {
			throw new IllegalArgumentException("Ride times are not valid");
		}
		if (!(ride.distanceMeters() >= 0) || !(ride.maxSpeedKmh() >= 0) || ride.overspeedCount() < 0) {
			throw new IllegalArgumentException("Ride statistics must not be negative");
		}
		List<double[]> path = ride.path() != null ? ride.path() : List.of();
		if (path.size() > MAX_PATH_POINTS) {
			throw new IllegalArgumentException("A ride can have at most " + MAX_PATH_POINTS + " points");
		}
		if (path.stream().anyMatch(point -> point == null || point.length != 2 || !GeoUtils.isValid(point[0], point[1]))) {
			throw new IllegalArgumentException("Ride path contains an invalid position");
		}
	}

	private RideSession requireOwn(UUID userId, String rideId) {
		RideSession ride = repository.findById(rideId)
			.orElseThrow(() -> new IllegalArgumentException("Ride not found: " + rideId));
		requireOwner(ride, userId);
		return ride;
	}

	/** Answers "not found" for rides of other people, so ids cannot be probed. */
	private static void requireOwner(RideSession ride, UUID userId) {
		if (!userId.equals(ride.getUserId())) {
			throw new IllegalArgumentException("Ride not found: " + ride.getId());
		}
	}

	private RideView view(RideSession ride, boolean withPath) {
		double hours = Duration.between(ride.getStartedAt(), ride.getEndedAt()).toMillis() / 3_600_000.0;
		double average = hours > 0 ? ride.getDistanceMeters() / 1000 / hours : 0;
		return new RideView(ride.getId(), ride.getVehicle(), ride.getStartedAt(), ride.getEndedAt(), ride.getDistanceMeters(),
			Math.round(average * 10) / 10.0, ride.getMaxSpeedKmh(), ride.getOverspeedCount(), withPath ? readPath(ride) : null);
	}

	private String writePath(List<double[]> path) {
		try {
			return objectMapper.writeValueAsString(path != null ? path : List.of());
		} catch (JsonProcessingException e) {
			throw new IllegalArgumentException("Ride path could not be stored", e);
		}
	}

	private List<double[]> readPath(RideSession ride) {
		try {
			return ride.getPathJson() == null ? List.of() : List.of(objectMapper.readValue(ride.getPathJson(), double[][].class));
		} catch (JsonProcessingException e) {
			log.error("Stored path of ride {} is unreadable", ride.getId(), e);
			return List.of();
		}
	}
}
