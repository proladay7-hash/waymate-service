package com.waymate.service.traffic;

import com.waymate.service.common.GeoUtils.BoundingBox;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.common.RedisRateLimiterService;
import com.waymate.service.traffic.TrafficReport.Type;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Community reports: created by one rider, kept alive or removed by the votes of others. */
@Service
@RequiredArgsConstructor
@Slf4j
public class TrafficReportService {

	private static final int REPORTS_PER_HOUR = 20;
	private static final int DENIALS_TO_REMOVE = 2;
	/** A second report of the same type this close is treated as a confirmation of the first. */
	private static final double DUPLICATE_RADIUS_KM = 0.15;

	/** Old reports have no value, and positions people reported from should not be kept longer than needed. */
	private static final Duration KEEP_AFTER_EXPIRY = Duration.ofDays(7);

	private final TrafficReportRepository repository;
	private final RedisRateLimiterService rateLimiter;

	public record ReportView(UUID id, Type type, double lat, double lng, int confirmations, Instant createdAt, boolean mine) {
	}

	public List<ReportView> findActive(BoundingBox area, UUID viewerId) {
		return repository.findActive(area.south(), area.west(), area.north(), area.east()).stream()
			.map(report -> view(report, viewerId))
			.toList();
	}

	@Transactional
	public ReportView create(UUID userId, Type type, Double lat, Double lng) {
		if (type == null || !GeoUtils.isValid(lat, lng)) {
			throw new IllegalArgumentException("Report type and position are required");
		}
		rateLimiter.checkLimit("traffic_report", userId.toString(), REPORTS_PER_HOUR, 3600);

		BoundingBox nearby = GeoUtils.around(lat, lng, DUPLICATE_RADIUS_KM);
		Optional<UUID> duplicate = repository.findNewestActiveId(type, nearby.south(), nearby.west(), nearby.north(), nearby.east());
		if (duplicate.isPresent()) {
			return vote(userId, duplicate.get(), true);
		}
		Instant now = Instant.now();
		TrafficReport saved = repository.save(TrafficReport.builder()
			.type(type)
			.latitude(lat)
			.longitude(lng)
			.reporterId(userId)
			.createdAt(now)
			.expiresAt(now.plus(type.lifetime()))
			.build());
		log.info("Traffic report {} of type {} created", saved.getId(), type);
		return view(saved, userId);
	}

	/** @param stillThere true confirms the report and extends it, false votes for its removal */
	@Transactional
	public ReportView vote(UUID userId, UUID reportId, boolean stillThere) {
		TrafficReport report = repository.findByIdForUpdate(reportId)
			.orElseThrow(() -> new IllegalArgumentException("Report not found: " + reportId));
		boolean own = userId.equals(report.getReporterId());
		if (own && !stillThere) {
			report.setExpiresAt(Instant.now()); // The reporter can withdraw their own report.
			return view(repository.save(report), userId);
		}
		if (own || !report.getVoterIds().add(userId)) {
			return view(report, userId); // Every rider counts once.
		}
		if (stillThere) {
			report.setConfirmations(report.getConfirmations() + 1);
			report.setExpiresAt(Instant.now().plus(report.getType().lifetime()));
		} else {
			report.setDenials(report.getDenials() + 1);
			if (report.getDenials() >= DENIALS_TO_REMOVE && report.getDenials() > report.getConfirmations()) {
				report.setExpiresAt(Instant.now());
			}
		}
		return view(repository.save(report), userId);
	}

	@Scheduled(fixedDelay = 6 * 3_600_000L, initialDelay = 10 * 60_000L)
	public void deleteExpired() {
		try {
			repository.deleteExpiredBefore(Instant.now().minus(KEEP_AFTER_EXPIRY));
		} catch (Exception e) {
			log.warn("Could not delete expired traffic reports: {}", e.getMessage());
		}
	}

	private static ReportView view(TrafficReport report, UUID viewerId) {
		return new ReportView(report.getId(), report.getType(), report.getLatitude(), report.getLongitude(),
			report.getConfirmations(), report.getCreatedAt(), viewerId.equals(report.getReporterId()));
	}
}
