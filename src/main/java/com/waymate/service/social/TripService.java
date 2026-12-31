package com.waymate.service.social;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.notification.NotificationRequested;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service managing adventure trips and scenic motorcycle routes.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TripService {

	private final TripRepository tripRepository;
	private final RiderDirectory riders;
	private final ApplicationEventPublisher events;

	public List<Trip> getAllTrips() {
		return tripRepository.findAllActiveTrips();
	}

	public Optional<Trip> getTripById(String id) {
		return tripRepository.findById(id);
	}

	@Transactional
	public Trip createTrip(Trip trip) {
		if (trip == null || trip.getTitle() == null || trip.getTitle().isBlank()) {
			throw new IllegalArgumentException("A trip needs a title");
		}
		if (trip.getId() == null || trip.getId().isBlank()) {
			trip.setId("trip-" + UUID.randomUUID().toString().substring(0, 8));
		}
		// Saving under an id that exists would overwrite that trip.
		tripRepository.findById(trip.getId()).ifPresent(existing -> {
			if (existing.getAuthorId() == null || !existing.getAuthorId().equals(trip.getAuthorId())) {
				throw new ForbiddenException("This trip belongs to another rider.");
			}
		});
		// The name shown on a trip is the one of the account, never one the app sends.
		Optional.ofNullable(trip.getAuthorId()).flatMap(riders::findById).ifPresent(author -> {
			trip.setRiderName(author.getName());
			trip.setRiderAvatar(author.getAvatar());
		});
		if (trip.getCreatedAt() == null) {
			trip.setCreatedAt(Instant.now());
		}
		trip.setUpdatedAt(Instant.now());
		Trip saved = tripRepository.save(trip);
		log.info("Trip {} published by {}", saved.getId(), saved.getAuthorId());
		return saved;
	}

	/** Tells the rider who published the trip that somebody wants to come along. */
	public void requestToJoin(String tripId, UUID riderId) {
		Trip trip = tripRepository.findById(tripId)
			.orElseThrow(() -> new IllegalArgumentException("Trip not found"));
		if (trip.getAuthorId() == null) {
			throw new IllegalArgumentException("This trip has no organizer to ask");
		}
		if (trip.getAuthorId().equals(riderId)) {
			throw new IllegalArgumentException("This is your own trip");
		}
		User rider = riders.findById(riderId).orElse(null);
		String name = rider != null && rider.getName() != null ? rider.getName() : "A rider";
		events.publishEvent(NotificationRequested.forRider(trip.getAuthorId(), name + " wants to join your trip",
			name + " asked to join \"" + trip.getTitle() + "\".", "TRIP_JOIN_REQUEST", riderId, name,
			rider != null ? rider.getAvatar() : null, tripId));
		log.info("Rider {} asked to join trip {}", riderId, tripId);
	}

	@Transactional
	public List<Trip> saveAll(List<Trip> trips) {
		if (trips == null || trips.isEmpty()) {
			return List.of();
		}
		trips.forEach(t -> {
			if (t.getId() == null || t.getId().isBlank()) {
				t.setId("trip-" + UUID.randomUUID().toString().substring(0, 8));
			}
			if (t.getCreatedAt() == null) {
				t.setCreatedAt(Instant.now());
			}
			t.setUpdatedAt(Instant.now());
		});
		return tripRepository.saveAll(trips);
	}
}
