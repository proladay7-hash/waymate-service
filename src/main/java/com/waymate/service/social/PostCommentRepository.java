package com.waymate.service.social;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PostCommentRepository extends JpaRepository<PostComment, UUID> {

	@Query("select c from PostComment c where c.postId = :postId and c.isDeleted = false order by c.createdAt")
	List<PostComment> findCommentsByPostId(@Param("postId") UUID postId);

	/** Waits until nobody else is changing the likes of this comment. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select c from PostComment c where c.id = :id")
	Optional<PostComment> findByIdForUpdate(@Param("id") UUID id);
}
