package com.waymate.service.identity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends JpaRepository<User, UUID>, RiderDirectory {

	@Override
	Optional<User> findById(UUID id);

	Optional<User> findByEmail(String email);

	boolean existsByEmail(String email);

	@Override
	@Query("""
		select u from User u
		where (locate(lower(:query), lower(u.name)) > 0 or u.email = lower(:query)) and u.isDeleted = false
		order by u.name limit 25
		""")
	List<User> searchUsers(@Param("query") String query);

	@Override
	@Query("select u from User u where u.id in :ids")
	List<User> findProfilesByIds(@Param("ids") Collection<UUID> ids);

	@Override
	@Query("select u.id from User u where u.id in :ids")
	Set<UUID> findExistingIds(@Param("ids") Collection<UUID> ids);

	/** One statement, because phones report their position often and nothing else of the account changes. */
	@Override
	@Transactional
	@Modifying
	@Query(nativeQuery = true, value = """
		update users set latitude = :lat, longitude = :lng, location_updated_at = now() where id = :id
		""")
	void updateLocation(@Param("id") UUID id, @Param("lat") double lat, @Param("lng") double lng);

	@Override
	@Query("""
		select u from User u
		where u.id <> :senderId and u.isDeleted = false
			and (u.latitude is null or u.longitude is null
				or (u.latitude between :south and :north and u.longitude between :west and :east))
		limit 5000
		""")
	List<User> findSosCandidates(@Param("senderId") UUID senderId, @Param("south") double south,
	                             @Param("west") double west, @Param("north") double north, @Param("east") double east);
}
