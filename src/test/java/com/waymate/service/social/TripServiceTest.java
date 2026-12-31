package com.waymate.service.social;

import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.notification.NotificationRequested;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TripServiceTest {

	@Mock
	private TripRepository tripRepository;

	@Mock
	private RiderDirectory riders;

	@Mock
	private ApplicationEventPublisher events;

	@InjectMocks
	private TripService tripService;

	private Trip sampleTrip;

	@BeforeEach
	void setUp() {
		sampleTrip = Trip.builder()
			.id("trip-hai-van")
			.title("Hai Van Pass Adventure")
			.distanceKm(21.0)
			.duration("1.5 hours")
			.bikeModel("BMW S1000RR")
			.createdAt(Instant.now())
			.build();
	}

	@Test
	@DisplayName("getAllTrips returns list of active trips")
	void getAllTrips_Success() {
		when(tripRepository.findAllActiveTrips()).thenReturn(List.of(sampleTrip));

		List<Trip> trips = tripService.getAllTrips();

		assertNotNull(trips);
		assertEquals(1, trips.size());
		assertEquals("Hai Van Pass Adventure", trips.get(0).getTitle());
	}

	@Test
	@DisplayName("getTripById returns trip when present")
	void getTripById_Found() {
		when(tripRepository.findById("trip-hai-van")).thenReturn(Optional.of(sampleTrip));

		Optional<Trip> result = tripService.getTripById("trip-hai-van");

		assertTrue(result.isPresent());
		assertEquals("Hai Van Pass Adventure", result.get().getTitle());
	}

	@Test
	@DisplayName("createTrip sets ID if missing and saves")
	void createTrip_GeneratesId() {
		Trip newTrip = Trip.builder().title("Da Lat Foggy Trail").build();
		when(tripRepository.save(any(Trip.class))).thenAnswer(inv -> inv.getArgument(0));

		Trip created = tripService.createTrip(newTrip);

		assertNotNull(created);
		assertNotNull(created.getId());
		assertTrue(created.getId().startsWith("trip-"));
		assertNotNull(created.getCreatedAt());
	}

	@Test
	@DisplayName("saveAll sets IDs and timestamps for batch trips")
	void saveAll_BatchTrips() {
		Trip t1 = Trip.builder().title("Route 1").build();
		Trip t2 = Trip.builder().title("Route 2").build();
		when(tripRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

		List<Trip> saved = tripService.saveAll(List.of(t1, t2));

		assertNotNull(saved);
		assertEquals(2, saved.size());
		assertNotNull(saved.get(0).getId());
		assertNotNull(saved.get(1).getId());
	}

	@Test
	@DisplayName("createTrip rejects a trip without title")
	void createTrip_NeedsTitle() {
		assertThrows(IllegalArgumentException.class, () -> tripService.createTrip(null));
		assertThrows(IllegalArgumentException.class, () -> tripService.createTrip(Trip.builder().title(" ").build()));
		assertEquals(List.of(), tripService.saveAll(null));
	}

	@Test
	@DisplayName("requestToJoin notifies the organizer")
	void requestToJoin_NotifiesOrganizer() {
		UUID organizer = UUID.randomUUID();
		UUID rider = UUID.randomUUID();
		sampleTrip.setAuthorId(organizer);
		when(tripRepository.findById("trip-hai-van")).thenReturn(Optional.of(sampleTrip));
		when(riders.findById(rider)).thenReturn(Optional.of(User.builder().id(rider).name("Binh").build()));

		tripService.requestToJoin("trip-hai-van", rider);

		verify(events).publishEvent(argThat((Object event) -> event instanceof NotificationRequested n
			&& n.recipients().getFirst().userId().equals(organizer) && n.senderId().equals(rider) && n.title().contains("Binh")
			&& n.pushBody().contains("Hai Van Pass") && n.type().equals("TRIP_JOIN_REQUEST") && n.referenceId().equals("trip-hai-van")));
	}

	@Test
	@DisplayName("requestToJoin refuses trips without organizer and the rider's own trip")
	void requestToJoin_Refused() {
		UUID rider = UUID.randomUUID();
		when(tripRepository.findById("trip-hai-van")).thenReturn(Optional.of(sampleTrip));
		assertThrows(IllegalArgumentException.class, () -> tripService.requestToJoin("trip-hai-van", rider));

		sampleTrip.setAuthorId(rider);
		assertThrows(IllegalArgumentException.class, () -> tripService.requestToJoin("trip-hai-van", rider));
		verifyNoInteractions(events);
	}
}
