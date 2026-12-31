package com.waymate.service.chat;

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

public interface ChatRoomRepository extends JpaRepository<ChatRoom, UUID> {

	@Query("""
		select r from ChatRoom r
		where :userId member of r.memberIds and r.isDeleted = false
		order by coalesce(r.lastMessageTime, r.createdAt) desc
		""")
	List<ChatRoom> findRoomsByUserId(@Param("userId") UUID userId);

	Optional<ChatRoom> findByDirectKey(String directKey);

	/** Waits until nobody else is changing the members of this room. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from ChatRoom r where r.id = :id")
	Optional<ChatRoom> findByIdForUpdate(@Param("id") UUID id);

	/** Touches only the preview, and never replaces it with an older message. */
	@Transactional
	@Modifying
	@Query("""
		update ChatRoom r set r.lastMessageContent = :preview, r.lastMessageSender = :sender,
			r.lastMessageTime = :sentAt, r.updatedAt = instant
		where r.id = :roomId and (r.lastMessageTime is null or r.lastMessageTime <= :sentAt)
		""")
	void updateLastMessage(@Param("roomId") UUID roomId, @Param("preview") String preview,
	                       @Param("sender") String sender, @Param("sentAt") Instant sentAt);
}
