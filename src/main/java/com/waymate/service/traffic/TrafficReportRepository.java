package com.waymate.service.traffic;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TrafficReportRepository extends JpaRepository<TrafficReport, UUID> {

	@Query("""
		select r from TrafficReport r
		where r.latitude between :south and :north and r.longitude between :west and :east and r.expiresAt > instant
		order by r.createdAt desc limit 200
		""")
	List<TrafficReport> findActive(@Param("south") double south, @Param("west") double west,
	                               @Param("north") double north, @Param("east") double east);

	/** Only the id: a report that was read before it is locked would show its old votes afterwards. */
	@Query("""
		select r.id from TrafficReport r
		where r.type = :type and r.latitude between :south and :north and r.longitude between :west and :east
			and r.expiresAt > instant
		order by r.createdAt desc limit 1
		""")
	Optional<UUID> findNewestActiveId(@Param("type") TrafficReport.Type type, @Param("south") double south, @Param("west") double west,
	                                  @Param("north") double north, @Param("east") double east);

	/** Waits until nobody else is voting on this report. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from TrafficReport r where r.id = :id")
	Optional<TrafficReport> findByIdForUpdate(@Param("id") UUID id);

	/** The database deletes the votes with the report. */
	@Transactional
	@Modifying
	@Query(nativeQuery = true, value = "delete from traffic_reports where expires_at < :before")
	int deleteExpiredBefore(@Param("before") Instant before);
}
