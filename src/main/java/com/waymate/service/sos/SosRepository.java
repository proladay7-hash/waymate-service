package com.waymate.service.sos;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SosRepository extends JpaRepository<Sos, UUID> {

	@Override
	@EntityGraph(attributePaths = "user")
	Optional<Sos> findById(UUID id);

	@Query("select s from Sos s left join fetch s.user where s.isDeleted = false order by s.createdAt desc")
	List<Sos> findAllActiveSos();

	/** Waits until nobody else is changing the status, so that a helper cannot reopen an SOS that was just closed. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from Sos s where s.id = :id")
	Optional<Sos> findByIdForUpdate(@Param("id") UUID id);

	@Query("""
		select s.id from Sos s
		where s.alertedAt is null and s.status = 'PENDING' and s.createdAt between :from and :to
		order by s.createdAt
		""")
	List<UUID> findNotAlerted(@Param("from") Instant from, @Param("to") Instant to);
}
