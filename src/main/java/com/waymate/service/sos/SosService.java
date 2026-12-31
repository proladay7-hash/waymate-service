package com.waymate.service.sos;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.garage.VehicleService;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service managing emergency SOS requests. {@link SosAlertService} alerts the riders nearby.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SosService {

	private final SosRepository sosRepository;
	private final RiderDirectory riders;
	private final VehicleService vehicles;
	private final ApplicationEventPublisher events;

	private static final Set<String> CLOSED = Set.of("RESOLVED", "CANCELLED");
	private static final Set<String> STATUSES = Set.of("PENDING", "HELPING", "RESOLVED", "CANCELLED");

	/**
	 * Store an emergency SOS request. Riders nearby are alerted right after the commit, so that a problem with
	 * alerting can never undo the SOS itself.
	 */
	@Transactional
	public SosResponse createSos(SosRequest request) {
		Optional<User> userOpt = request.getUserId() != null ? riders.findById(request.getUserId()) : Optional.empty();
		User user = userOpt.orElse(null);

		// Resolve bike info if not provided
		String bikeInfo = request.getBikeInfo();
		if (isBlank(bikeInfo) && user != null) {
			bikeInfo = vehicles.describeFirst(user.getId()).orElse(null);
		}

		String phone = request.getPhoneNumber();
		if ((phone == null || phone.isBlank()) && user != null) {
			phone = user.getPhoneNumber();
		}

		// Riders act on this position, so it must be real: the GPS fix sent now, else the last one we stored.
		Double latitude = request.getLatitude();
		Double longitude = request.getLongitude();
		boolean liveFix = GeoUtils.isValid(latitude, longitude);
		if (!liveFix && user != null) {
			latitude = user.getLatitude();
			longitude = user.getLongitude();
		}
		if (!GeoUtils.isValid(latitude, longitude)) {
			throw new IllegalArgumentException("Your GPS position is needed to send an SOS. Please turn on location and try again.");
		}

		String location = isBlank(request.getLocation())
			? String.format(Locale.ROOT, "%.5f, %.5f", latitude, longitude)
			: request.getLocation();
		Sos sos = Sos.builder()
			.name(isBlank(request.getName()) ? "Emergency Roadside Assistance" : request.getName())
			.location(liveFix ? location : location + " (last known position)")
			.latitude(latitude)
			.longitude(longitude)
			.userId(request.getUserId())
			.description(request.getDescription())
			.phoneNumber(phone)
			.bikeInfo(bikeInfo)
			.status("PENDING")
			.user(user)
			.build();

		Sos saved = sosRepository.save(sos);
		log.info("Saved new SOS [id={}, user={}, location={}]", saved.getId(), request.getUserId(), saved.getLocation());

		if (user != null && liveFix) {
			riders.updateLocation(user.getId(), latitude, longitude);
		}
		events.publishEvent(new SosCreated(saved.getId()));
		return SosResponse.fromSos(saved);
	}

	private static boolean isBlank(String text) {
		return text == null || text.isBlank();
	}

	/**
	 * Get all active SOS requests, with calculated distance relative to caller if coordinates provided.
	 */
	public List<SosResponse> getActiveSos(Double currentLat, Double currentLng) {
		List<Sos> list = sosRepository.findAllActiveSos();
		return list.stream().map(s -> {
			SosResponse resp = SosResponse.fromSos(s);
			if (GeoUtils.isValid(currentLat, currentLng) && GeoUtils.isValid(s.getLatitude(), s.getLongitude())) {
				double dist = GeoUtils.distanceKm(currentLat, currentLng, s.getLatitude(), s.getLongitude());
				resp.setDistanceKm(Math.round(dist * 10.0) / 10.0);
			}
			return resp;
		}).collect(Collectors.toList());
	}

	/**
	 * Get detailed SOS by ID.
	 */
	public SosResponse getSosById(UUID sosId) {
		Sos sos = sosRepository.findById(sosId)
			.orElseThrow(() -> new IllegalArgumentException("SOS request not found with id: " + sosId));
		return SosResponse.fromSos(sos);
	}

	/**
	 * Resolve or cancel an SOS request. Other riders can only announce that they are on their way: closing
	 * somebody else's SOS could leave them without help.
	 */
	@Transactional
	public SosResponse updateStatus(UUID sosId, String status, UUID userId) {
		String newStatus = isBlank(status) ? "RESOLVED" : status.trim().toUpperCase(Locale.ROOT);
		if (!STATUSES.contains(newStatus)) {
			throw new IllegalArgumentException("Unknown SOS status: " + status);
		}
		Sos sos = sosRepository.findByIdForUpdate(sosId)
			.orElseThrow(() -> new IllegalArgumentException("SOS request not found with id: " + sosId));
		if (!userId.equals(sos.getUserId())) {
			if (!"HELPING".equals(newStatus)) {
				throw new ForbiddenException("Only the rider who sent this SOS can close it.");
			}
			if (CLOSED.contains(String.valueOf(sos.getStatus()))) {
				throw new IllegalArgumentException("This SOS is already closed.");
			}
		}
		sos.setStatus(newStatus);
		return SosResponse.fromSos(sosRepository.save(sos));
	}
}
