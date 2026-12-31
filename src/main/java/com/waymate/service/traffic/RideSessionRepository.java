package com.waymate.service.traffic;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RideSessionRepository extends JpaRepository<RideSession, String> {

	@Query("select r from RideSession r where r.userId = :userId order by r.startedAt desc limit 100")
	List<RideSession> findRecent(@Param("userId") UUID userId);
}
