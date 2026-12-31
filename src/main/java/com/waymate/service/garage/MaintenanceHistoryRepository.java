package com.waymate.service.garage;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MaintenanceHistoryRepository extends JpaRepository<MaintenanceHistory, UUID> {

	@EntityGraph(attributePaths = "maintenances")
	List<MaintenanceHistory> findByVehicleIdOrderByCreatedAtDesc(UUID vehicleId);

	@Query("select count(h) > 0 from MaintenanceHistory h where h.id = :historyId and h.vehicle.user.id = :userId")
	boolean isOwnedBy(@Param("historyId") UUID historyId, @Param("userId") UUID userId);

	/** Locked, so that two edits of the same record run one after the other. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select h from MaintenanceHistory h where h.id = :id")
	Optional<MaintenanceHistory> findByIdForUpdate(@Param("id") UUID id);
}
