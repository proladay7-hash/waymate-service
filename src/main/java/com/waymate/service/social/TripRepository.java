package com.waymate.service.social;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TripRepository extends JpaRepository<Trip, String> {

	@Query("select t from Trip t where t.isDeleted = false order by t.createdAt desc")
	List<Trip> findAllActiveTrips();
}
