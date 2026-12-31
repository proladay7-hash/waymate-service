package com.waymate.service.map;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface SharedRouteRepository extends JpaRepository<SharedRoute, String> {

	/** Routes that touch the rectangle, the most followed first. */
	@Query("""
		select r from SharedRoute r
		where r.south <= :north and r.north >= :south and r.west <= :east and r.east >= :west
		order by r.followCount desc, r.createdAt desc limit 50
		""")
	List<SharedRoute> findInArea(@Param("south") double south, @Param("west") double west,
	                             @Param("north") double north, @Param("east") double east);

	@Query("select r from SharedRoute r where r.authorId = :authorId order by r.createdAt desc limit 100")
	List<SharedRoute> findByAuthor(@Param("authorId") UUID authorId);

	/** @return 1 when this rider follows the route for the first time, else 0 */
	@Transactional
	@Modifying
	@Query(nativeQuery = true, value = """
		insert into route_follows (route_id, user_id) values (:routeId, :userId) on conflict do nothing
		""")
	int addFollow(@Param("routeId") String routeId, @Param("userId") UUID userId);

	/** Adds in the database, so that two riders at the same moment count as two. */
	@Transactional
	@Modifying
	@Query("update SharedRoute r set r.followCount = r.followCount + 1 where r.id = :routeId")
	void incrementFollowCount(@Param("routeId") String routeId);

	@Query("select r.followCount from SharedRoute r where r.id = :routeId")
	long getFollowCount(@Param("routeId") String routeId);
}
