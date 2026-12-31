package com.waymate.service.social;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FriendshipRepository extends JpaRepository<Friendship, UUID> {

	@Query("""
		select f from Friendship f
		where (f.user1Id = :userId or f.user2Id = :userId) and f.status = 'ACCEPTED' and f.isDeleted = false
		""")
	List<Friendship> findAcceptedFriends(@Param("userId") UUID userId);

	@Query("""
		select f from Friendship f
		where (f.user1Id = :userId or f.user2Id = :userId) and f.status = 'PENDING'
			and f.actionUserId <> :userId and f.isDeleted = false
		""")
	List<Friendship> findPendingIncomingRequests(@Param("userId") UUID userId);

	@Query("""
		select f from Friendship f
		where (f.user1Id = :u1 and f.user2Id = :u2) or (f.user1Id = :u2 and f.user2Id = :u1)
		""")
	Optional<Friendship> findRelationshipBetween(@Param("u1") UUID u1, @Param("u2") UUID u2);
}
