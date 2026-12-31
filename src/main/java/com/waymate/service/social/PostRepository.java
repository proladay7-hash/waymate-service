package com.waymate.service.social;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PostRepository extends JpaRepository<Post, UUID> {

	@Query("select p from Post p where p.isDeleted = false order by p.createdAt desc")
	List<Post> findAllActivePosts();

	@Query("select p from Post p where p.authorId = :authorId and p.isDeleted = false order by p.createdAt desc")
	List<Post> findPostsByAuthorId(@Param("authorId") UUID authorId);

	/** Waits until nobody else is changing the counters of this post. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Post p where p.id = :id")
	Optional<Post> findByIdForUpdate(@Param("id") UUID id);
}
