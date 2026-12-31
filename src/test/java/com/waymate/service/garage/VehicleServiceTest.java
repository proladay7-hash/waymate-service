package com.waymate.service.garage;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VehicleServiceTest {

	@Mock
	private VehicleRepository vehicleRepository;

	@Mock
	private RiderDirectory riders;

	@InjectMocks
	private VehicleService vehicleService;

	private UUID userId;
	private UUID vehicleId;
	private User user;
	private Vehicle vehicle;

	@BeforeEach
	void setUp() {
		userId = UUID.randomUUID();
		vehicleId = UUID.randomUUID();

		user = User.builder()
			.id(userId)
			.name("Rider")
			.email("rider@waymate.com")
			.build();

		vehicle = Vehicle.builder()
			.id(vehicleId)
			.name("YZF-R1M")
			.brand("Yamaha")
			.plateNumber("59-A1 12345")
			.capacity(1000.0)
			.odo(12000)
			.date(2023)
			.user(user)
			.build();
	}

	@Test
	@DisplayName("getAllByUserId returns mapped list of vehicle responses")
	void getAllByUserId_Success() {
		when(vehicleRepository.findByUserIdOrderByCreatedAt(userId)).thenReturn(List.of(vehicle));

		List<VehicleResponse> responses = vehicleService.getAllByUserId(userId);

		assertNotNull(responses);
		assertEquals(1, responses.size());
		assertEquals("YZF-R1M", responses.get(0).getName());
		assertEquals("Yamaha", responses.get(0).getBrand());
	}

	@Test
	@DisplayName("createVehicle creates and returns vehicle for valid user")
	void createVehicle_Success() {
		CreateVehicleRequest request = CreateVehicleRequest.builder()
			.name("BMW S1000RR")
			.brand("BMW")
			.plateNumber("29-B1 99999")
			.capacity(999.0)
			.odo(5000)
			.date(2024)
			.build();

		when(riders.findById(userId)).thenReturn(Optional.of(user));
		when(vehicleRepository.save(any(Vehicle.class))).thenAnswer(invocation -> {
			Vehicle v = invocation.getArgument(0);
			v.setId(UUID.randomUUID());
			return v;
		});

		VehicleResponse response = vehicleService.createVehicle(userId, request);

		assertNotNull(response);
		assertEquals("BMW S1000RR", response.getName());
		assertEquals("BMW", response.getBrand());
		verify(vehicleRepository).save(any(Vehicle.class));
	}

	@Test
	@DisplayName("createVehicle throws IllegalArgumentException when user not found")
	void createVehicle_UserNotFound_ThrowsException() {
		CreateVehicleRequest request = CreateVehicleRequest.builder().name("Bike").build();
		when(riders.findById(userId)).thenReturn(Optional.empty());

		assertThrows(IllegalArgumentException.class, () -> vehicleService.createVehicle(userId, request));
		verify(vehicleRepository, never()).save(any());
	}

	@Test
	@DisplayName("updateVehicle updates vehicle fields")
	void updateVehicle_Success() {
		UpdateVehicleRequest request = UpdateVehicleRequest.builder()
			.id(vehicleId)
			.name("YZF-R1M Track Edition")
			.odo(15000)
			.build();

		when(vehicleRepository.findById(vehicleId)).thenReturn(Optional.of(vehicle));
		when(vehicleRepository.existsByIdAndUserId(vehicleId, userId)).thenReturn(true);
		when(vehicleRepository.save(any(Vehicle.class))).thenAnswer(invocation -> invocation.getArgument(0));

		VehicleResponse response = vehicleService.updateVehicle(request, userId);

		assertNotNull(response);
		assertEquals("YZF-R1M Track Edition", response.getName());
		assertEquals((Integer) 15000, response.getOdo());
	}

	@Test
	@DisplayName("deleteVehicle invokes cascade delete")
	void deleteVehicle_Success() {
		when(vehicleRepository.findById(vehicleId)).thenReturn(Optional.of(vehicle));
		when(vehicleRepository.existsByIdAndUserId(vehicleId, userId)).thenReturn(true);

		vehicleService.deleteVehicle(vehicleId, userId);

		verify(vehicleRepository).delete(vehicle);
	}

	@Test
	@DisplayName("deleteVehicle throws when vehicle not found")
	void deleteVehicle_NotFound_ThrowsException() {
		when(vehicleRepository.findById(vehicleId)).thenReturn(Optional.empty());

		assertThrows(IllegalArgumentException.class, () -> vehicleService.deleteVehicle(vehicleId, userId));
		verify(vehicleRepository, never()).delete(any());
	}

	@Test
	@DisplayName("another rider's vehicle can be neither changed nor deleted")
	void otherRider_IsForbidden() {
		UUID stranger = UUID.randomUUID();
		when(vehicleRepository.findById(vehicleId)).thenReturn(Optional.of(vehicle));

		assertThrows(ForbiddenException.class, () -> vehicleService.updateVehicle(UpdateVehicleRequest.builder().id(vehicleId).build(), stranger));
		assertThrows(ForbiddenException.class, () -> vehicleService.deleteVehicle(vehicleId, stranger));
		verify(vehicleRepository, never()).save(any());
		verify(vehicleRepository, never()).delete(any());
	}
}
