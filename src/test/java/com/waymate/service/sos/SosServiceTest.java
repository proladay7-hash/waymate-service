package com.waymate.service.sos;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.garage.VehicleService;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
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
class SosServiceTest {

	@Mock
	private SosRepository sosRepository;

	@Mock
	private RiderDirectory riders;

	@Mock
	private VehicleService vehicles;

	@Mock
	private ApplicationEventPublisher events;

	@InjectMocks
	private SosService sosService;

	private UUID userId;
	private UUID sosId;
	private User user;
	private Sos sampleSos;

	@BeforeEach
	void setUp() {
		userId = UUID.randomUUID();
		sosId = UUID.randomUUID();

		user = User.builder()
			.id(userId)
			.name("Stuck Rider")
			.phoneNumber("0901234567")
			.latitude(11.9404)
			.longitude(108.4583)
			.build();

		sampleSos = Sos.builder()
			.id(sosId)
			.name("Flat Tire Assistance")
			.location("Prenn Pass, Da Lat")
			.latitude(11.9404)
			.longitude(108.4583)
			.userId(userId)
			.status("PENDING")
			.user(user)
			.createdAt(Instant.now())
			.build();
	}

	@Test
	@DisplayName("createSos stores the SOS and the position, and asks for the alert")
	void createSos_Success() {
		SosRequest request = SosRequest.builder()
			.name("Dead Battery")
			.location("Da Lat")
			.latitude(11.9404)
			.longitude(108.4583)
			.userId(userId)
			.build();

		when(riders.findById(userId)).thenReturn(Optional.of(user));
		when(sosRepository.save(any(Sos.class))).thenAnswer(inv -> {
			Sos s = inv.getArgument(0);
			s.setId(sosId);
			return s;
		});

		SosResponse response = sosService.createSos(request);

		assertEquals("Dead Battery", response.getName());
		verify(riders).updateLocation(userId, 11.9404, 108.4583);
		verify(events).publishEvent(new SosCreated(sosId));
	}

	@Test
	@DisplayName("createSos refuses to invent a position")
	void createSos_WithoutPosition_IsRejected() {
		SosRequest request = SosRequest.builder().name("Dead Battery").build();

		assertThrows(IllegalArgumentException.class, () -> sosService.createSos(request));
		verify(sosRepository, never()).save(any());
	}

	@Test
	@DisplayName("getActiveSos computes distances relative to user coords")
	void getActiveSos_CalculatesDistances() {
		when(sosRepository.findAllActiveSos()).thenReturn(List.of(sampleSos));

		List<SosResponse> results = sosService.getActiveSos(11.9500, 108.4600);

		assertNotNull(results);
		assertEquals(1, results.size());
		assertNotNull(results.get(0).getDistanceKm());
		assertTrue(results.get(0).getDistanceKm() > 0);
	}

	@Test
	@DisplayName("getSosById returns response when found")
	void getSosById_Found() {
		when(sosRepository.findById(sosId)).thenReturn(Optional.of(sampleSos));

		SosResponse response = sosService.getSosById(sosId);

		assertNotNull(response);
		assertEquals("Flat Tire Assistance", response.getName());
	}

	@Test
	@DisplayName("updateStatus modifies status to RESOLVED")
	void updateStatus_Success() {
		when(sosRepository.findByIdForUpdate(sosId)).thenReturn(Optional.of(sampleSos));
		when(sosRepository.save(any(Sos.class))).thenAnswer(inv -> inv.getArgument(0));

		SosResponse res = sosService.updateStatus(sosId, "RESOLVED", sampleSos.getUserId());

		assertNotNull(res);
		assertEquals("RESOLVED", res.getStatus());
	}

	@Test
	@DisplayName("other riders can offer help but not close the SOS")
	void updateStatus_ByOtherRider() {
		UUID helper = UUID.randomUUID();
		when(sosRepository.findByIdForUpdate(sosId)).thenReturn(Optional.of(sampleSos));
		when(sosRepository.save(any(Sos.class))).thenAnswer(inv -> inv.getArgument(0));

		assertEquals("HELPING", sosService.updateStatus(sosId, "HELPING", helper).getStatus());
		assertThrows(ForbiddenException.class, () -> sosService.updateStatus(sosId, "RESOLVED", helper));
		assertThrows(IllegalArgumentException.class, () -> sosService.updateStatus(sosId, "whatever", sampleSos.getUserId()));
	}

	@Test
	@DisplayName("calculateDistanceKm returns accurate Haversine distance")
	void calculateDistanceKm_Accurate() {
		// Ho Chi Minh City (10.7769, 106.7009) to Vung Tau (10.3460, 107.0843) ~ 65-75 km
		double dist = GeoUtils.distanceKm(10.7769, 106.7009, 10.3460, 107.0843);
		assertTrue(dist > 50 && dist < 100);
	}
}

