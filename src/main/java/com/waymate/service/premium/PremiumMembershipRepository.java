package com.waymate.service.premium;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface PremiumMembershipRepository extends JpaRepository<PremiumMembership, UUID> {

	/**
	 * Adds days to the remaining time, or starts now when there is none. One statement, so two orders paid at
	 * the same moment both count.
	 */
	@Transactional
	@Modifying
	@Query(nativeQuery = true, value = """
		insert into premium_memberships as m (user_id, plan_id, premium_until)
		values (:userId, :planId, now() + make_interval(days => :days))
		on conflict (user_id) do update set plan_id = excluded.plan_id,
			premium_until = greatest(m.premium_until, now()) + make_interval(days => :days)
		""")
	void extend(@Param("userId") UUID userId, @Param("planId") String planId, @Param("days") int days);
}
