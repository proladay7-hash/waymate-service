package com.waymate.service.chat;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, UUID> {

	/** Unread messages of one room. */
	interface RoomUnread {
		UUID getRoomId();

		long getUnread();
	}

	@Query("select m from Message m where m.roomId = :roomId and m.isDeleted = false order by m.createdAt desc limit :limit")
	List<Message> findRecentMessagesByRoomId(@Param("roomId") UUID roomId, @Param("limit") int limit);

	/** Waits until nobody else is changing the receipts of this message. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select m from Message m where m.id = :id")
	Optional<Message> findByIdForUpdate(@Param("id") UUID id);

	/**
	 * Unread messages per room, in one query for all rooms of the user. Rooms without unread messages are left out.
	 *
	 * <p>Unread is decided per user. The message status cannot be used: in a group it becomes READ as soon as a
	 * single member has opened the message.
	 */
	@Query("""
		select m.roomId as roomId, count(m) as unread from Message m
		where m.roomId in (select r.id from ChatRoom r where :userId member of r.memberIds and r.isDeleted = false)
			and (m.senderId is null or m.senderId <> :userId) and :userId not member of m.readByUserIds
			and m.isDeleted = false
		group by m.roomId
		""")
	List<RoomUnread> countUnreadPerRoom(@Param("userId") UUID userId);
}
