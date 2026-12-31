package com.waymate.service.premium;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubscriptionOrderRepository extends JpaRepository<SubscriptionOrder, String> {

	/** Waits until nobody else is working on this order: two reports of one payment run one after the other. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select o from SubscriptionOrder o where o.code = :code")
	Optional<SubscriptionOrder> findByCodeForUpdate(@Param("code") String code);
}
