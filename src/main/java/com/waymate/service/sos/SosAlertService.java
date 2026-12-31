package com.waymate.service.sos;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.chat.ChatWebSocketHandler;
import com.waymate.service.common.AfterCommit;
import com.waymate.service.common.AsyncConfig;
import com.waymate.service.common.GeoUtils.BoundingBox;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.notification.NotificationRequested.Recipient;
import com.waymate.service.notification.NotificationRequested;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Alerts riders within 10 km of an SOS, exactly once.
 *
 * <p>Normally right after the SOS is stored. {@code Sos.alertedAt} is set in the same transaction that asks for
 * the notifications, so an SOS whose alert failed, or whose server stopped too early, is still open and gets
 * another try every few seconds.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SosAlertService {

	private static final double RADIUS_KM = 10.0;
	private static final Duration FIRST_RETRY_AFTER = Duration.ofSeconds(10);
	/** An older call for help would only confuse. */
	private static final Duration GIVE_UP_AFTER = Duration.ofHours(6);

	private final SosRepository sosRepository;
	private final RiderDirectory riders;
	private final ChatWebSocketHandler chatWebSocketHandler;
	private final ApplicationEventPublisher events;
	private final TransactionTemplate transaction;
	private final ObjectMapper objectMapper;

	@Async(AsyncConfig.SOS_EXECUTOR)
	@TransactionalEventListener(fallbackExecution = true)
	public void onSosCreated(SosCreated event) {
		alert(event.sosId());
	}

	@Scheduled(fixedDelay = 10_000, initialDelay = 5_000)
	public void retryMissedAlerts() {
		Instant now = Instant.now();
		sosRepository.findNotAlerted(now.minus(GIVE_UP_AFTER), now.minus(FIRST_RETRY_AFTER)).forEach(this::alert);
	}

	void alert(UUID sosId) {
		try {
			transaction.executeWithoutResult(status -> {
				Sos sos = sosRepository.findByIdForUpdate(sosId).orElseThrow();
				if (sos.getAlertedAt() == null) {
					sos.setAlertedAt(Instant.now());
					sosRepository.save(sos);
					alertNearbyRiders(sos);
				}
			});
		} catch (Exception e) {
			log.error("SOS {} is saved but riders could not be alerted yet", sosId, e);
		}
	}

	/**
	 * Riders who never shared a position are alerted too, because in an emergency one alert too many is better
	 * than one too few, but they are told that the distance is unknown.
	 */
	private void alertNearbyRiders(Sos sos) {
		double lat = sos.getLatitude();
		double lng = sos.getLongitude();
		String senderName = sos.getUser() != null ? sos.getUser().getName() : "Nearby Rider";
		String senderAvatar = sos.getUser() != null ? sos.getUser().getAvatar() : null;
		BoundingBox box = GeoUtils.around(lat, lng, RADIUS_KM);

		List<Recipient> recipients = new ArrayList<>();
		for (User rider : riders.findSosCandidates(sos.getUserId(), box.south(), box.west(), box.north(), box.east())) {
			Double distance = GeoUtils.isValid(rider.getLatitude(), rider.getLongitude())
				? GeoUtils.distanceKm(lat, lng, rider.getLatitude(), rider.getLongitude())
				: null;
			if (rider.getId() == null || (distance != null && distance > RADIUS_KM)) {
				continue;
			}
			recipients.add(new Recipient(rider.getId(),
				String.format(Locale.ROOT, "%s needs bike help near %s (%s).", senderName, sos.getLocation(),
					distance != null ? String.format(Locale.ROOT, "approx. %.1f km away", distance) : "distance unknown"),
				metadata(sos, distance)));
		}
		events.publishEvent(new NotificationRequested("SOS", "🚨 SOS EMERGENCY: " + sos.getName(),
			senderName + " needs bike help near " + sos.getLocation() + ".",
			sos.getUserId(), senderName, senderAvatar, sos.getId().toString(), recipients));

		Map<String, Object> details = details(sos, senderName, senderAvatar);
		// Open apps show the alert at once, even while Kafka is down.
		List<UUID> alerted = recipients.stream().map(Recipient::userId).toList();
		AfterCommit.run(() -> {
			chatWebSocketHandler.broadcastSosAlert(details, alerted);
			log.info("SOS {} sent to {} riders", sos.getId(), alerted.size());
		});
	}

	private static Map<String, Object> details(Sos sos, String senderName, String senderAvatar) {
		Map<String, Object> details = new HashMap<>();
		details.put("id", sos.getId());
		details.put("name", sos.getName());
		details.put("location", sos.getLocation());
		details.put("latitude", sos.getLatitude());
		details.put("longitude", sos.getLongitude());
		details.put("senderId", sos.getUserId());
		details.put("senderName", senderName);
		details.put("senderAvatar", senderAvatar);
		details.put("phoneNumber", sos.getPhoneNumber());
		details.put("bikeInfo", sos.getBikeInfo());
		details.put("description", sos.getDescription());
		details.put("createdAt", sos.getCreatedAt().toString());
		return details;
	}

	private String metadata(Sos sos, Double distanceKm) {
		Map<String, Object> meta = new HashMap<>();
		meta.put("sosId", sos.getId().toString());
		meta.put("lat", sos.getLatitude());
		meta.put("lng", sos.getLongitude());
		meta.put("location", sos.getLocation());
		meta.put("distanceKm", distanceKm != null ? Math.round(distanceKm * 10.0) / 10.0 : null);
		meta.put("phone", sos.getPhoneNumber());
		meta.put("bikeInfo", sos.getBikeInfo());
		try {
			return objectMapper.writeValueAsString(meta);
		} catch (JsonProcessingException e) {
			log.warn("Could not serialise SOS metadata: {}", e.getMessage());
			return null;
		}
	}
}
