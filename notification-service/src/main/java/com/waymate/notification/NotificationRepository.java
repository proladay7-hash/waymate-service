package com.waymate.notification;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

	@Query("""
		select n from Notification n
		where n.userId = :userId and (n.senderId is null or n.senderId <> :userId)
			and (n.type is null or n.type <> 'CHAT_MESSAGE') and n.isDeleted = false
		order by n.createdAt desc limit 200
		""")
	List<Notification> findByUserId(@Param("userId") UUID userId);

	@Transactional
	@Modifying
	@Query("update Notification n set n.isRead = true, n.updatedAt = instant where n.userId = :userId and n.isRead = false")
	void markAllAsRead(@Param("userId") UUID userId);

	@Query("""
		select count(n) from Notification n
		where n.userId = :userId and (n.senderId is null or n.senderId <> :userId)
			and (n.type is null or n.type <> 'CHAT_MESSAGE') and n.isRead = false and n.isDeleted = false
		""")
	long countUnreadByUserId(@Param("userId") UUID userId);
}
