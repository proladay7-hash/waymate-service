package com.waymate.service.garage;

import com.waymate.service.identity.CurrentUserService;
import com.waymate.service.identity.TestLogin;
import java.util.List;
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
class VehicleControllerTest {

	@Mock
	private VehicleService vehicleService;

	@Spy
	private CurrentUserService currentUser = new CurrentUserService(null);

	@InjectMocks
	private VehicleController vehicleController;

	private UUID userId;
	private UUID vehicleId;
	private VehicleResponse sampleResponse;

	@BeforeEach
	void setUp() {
		userId = UUID.randomUUID();
		TestLogin.as(userId);
		vehicleId = UUID.randomUUID();
		sampleResponse = VehicleResponse.builder()
			.id(vehicleId)
			.name("Ducati Panigale V4S")
			.brand("Ducati")
			.build();
	}

	@Test
	@DisplayName("getAllByUser returns list of user vehicles with 200 OK")
	void getAllByUser_ReturnsOk() {
		when(vehicleService.getAllByUserId(userId)).thenReturn(List.of(sampleResponse));

		ResponseEntity<List<VehicleResponse>> response = vehicleController.getAllByUser(userId);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals(1, response.getBody().size());
		assertEquals("Ducati Panigale V4S", response.getBody().get(0).getName());
	}

	@Test
	@DisplayName("createVehicle creates vehicle and returns 201 CREATED")
	void createVehicle_ReturnsCreated() {
		CreateVehicleRequest request = CreateVehicleRequest.builder().name("Ducati Panigale V4S").build();
		when(vehicleService.createVehicle(userId, request)).thenReturn(sampleResponse);

		ResponseEntity<VehicleResponse> response = vehicleController.createVehicle(userId, request);

		assertNotNull(response);
		assertEquals(HttpStatus.CREATED, response.getStatusCode());
		assertEquals(vehicleId, response.getBody().getId());
	}

	@Test
	@DisplayName("updateVehicle updates vehicle and returns 202 ACCEPTED")
	void updateVehicle_ReturnsAccepted() {
		UpdateVehicleRequest request = UpdateVehicleRequest.builder().id(vehicleId).name("Updated").build();
		when(vehicleService.updateVehicle(request, userId)).thenReturn(sampleResponse);

		ResponseEntity<VehicleResponse> response = vehicleController.updateVehicle(request);

		assertNotNull(response);
		assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
	}

	@Test
	@DisplayName("deleteVehicle deletes vehicle and returns 204 NO_CONTENT")
	void deleteVehicle_ReturnsNoContent() {
		doNothing().when(vehicleService).deleteVehicle(vehicleId, userId);

		ResponseEntity<Void> response = vehicleController.deleteVehicle(vehicleId);

		assertNotNull(response);
		assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
		verify(vehicleService).deleteVehicle(vehicleId, userId);
	}
}

