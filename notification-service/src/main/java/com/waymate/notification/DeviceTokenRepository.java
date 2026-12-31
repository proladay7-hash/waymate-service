package com.waymate.notification;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface DeviceTokenRepository extends JpaRepository<DeviceToken, String> {

	List<DeviceToken> findByUserIdIn(Collection<UUID> userIds);

	/** One phone has one row, which moves to the account that signed in last. */
	@Transactional
	@Modifying
	@Query(nativeQuery = true, value = """
		insert into device_tokens (token, user_id, platform) values (:token, :userId, :platform)
		on conflict (token) do update set user_id = excluded.user_id, platform = excluded.platform, updated_at = now()
		""")
	void register(@Param("token") String token, @Param("userId") UUID userId, @Param("platform") String platform);

	@Transactional
	@Modifying
	@Query("delete from DeviceToken d where d.token = :token and d.userId = :userId")
	void deleteForUser(@Param("token") String token, @Param("userId") UUID userId);

	/** Not deleteById, which fails when another push has just removed the same phone. */
	@Transactional
	@Modifying
	@Query("delete from DeviceToken d where d.token = :token")
	void forget(@Param("token") String token);
}
