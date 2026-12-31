package com.waymate.service.garage;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VehicleCustomDraftRepository extends JpaRepository<VehicleCustomDraft, UUID> {

	List<VehicleCustomDraft> findByUserIdOrderByUpdatedAtDesc(UUID userId);
}
