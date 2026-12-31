package com.waymate.service.social;

import com.waymate.service.identity.CurrentUserService;
import com.waymate.service.identity.TestLogin;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TripControllerTest {

	@Mock
	private TripService tripService;

	@Spy
	private CurrentUserService currentUser = new CurrentUserService(null);

	@InjectMocks
	private TripController tripController;

	private Trip sampleTrip;

	@BeforeEach
	void setUp() {
		sampleTrip = Trip.builder()
			.id("trip-da-lat")
			.title("Da Lat Flower Trail")
			.distanceKm(45.0)
			.build();
	}

	@Test
	@DisplayName("getAllTrips returns 200 OK with list of trips")
	void getAllTrips_ReturnsOk() {
		when(tripService.getAllTrips()).thenReturn(List.of(sampleTrip));

		ResponseEntity<List<Trip>> response = tripController.getAllTrips();

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals(1, response.getBody().size());
	}

	@Test
	@DisplayName("getTripById returns 200 OK when trip exists")
	void getTripById_Found_ReturnsOk() {
		when(tripService.getTripById("trip-da-lat")).thenReturn(Optional.of(sampleTrip));

		ResponseEntity<Trip> response = tripController.getTripById("trip-da-lat");

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals("Da Lat Flower Trail", response.getBody().getTitle());
	}

	@Test
	@DisplayName("getTripById returns 404 NOT_FOUND when trip does not exist")
	void getTripById_NotFound_Returns404() {
		when(tripService.getTripById("unknown")).thenReturn(Optional.empty());

		ResponseEntity<Trip> response = tripController.getTripById("unknown");

		assertNotNull(response);
		assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
	}

	@Test
	@DisplayName("createTrip returns 201 CREATED with new trip")
	void createTrip_ReturnsCreated() {
		when(tripService.createTrip(any(Trip.class))).thenReturn(sampleTrip);

		UUID me = UUID.randomUUID();
		TestLogin.as(me);
		ResponseEntity<Trip> response = tripController.createTrip(sampleTrip);

		assertNotNull(response);
		assertEquals(HttpStatus.CREATED, response.getStatusCode());
		assertEquals("Da Lat Flower Trail", response.getBody().getTitle());
		assertEquals(me, sampleTrip.getAuthorId());
	}
}

