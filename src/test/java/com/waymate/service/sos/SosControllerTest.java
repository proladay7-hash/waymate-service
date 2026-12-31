package com.waymate.service.sos;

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
class SosControllerTest {

	@Mock
	private SosService sosService;

	@Spy
	private CurrentUserService currentUser = new CurrentUserService(null);

	@InjectMocks
	private SosController sosController;

	private final UUID userId = UUID.randomUUID();
	private UUID sosId;
	private SosResponse sampleResponse;

	@BeforeEach
	void setUp() {
		sosId = UUID.randomUUID();
		TestLogin.as(userId);
		sampleResponse = SosResponse.builder()
			.id(sosId)
			.name("Out of fuel alert")
			.location("National Highway 20")
			.status("PENDING")
			.build();
	}

	@Test
	@DisplayName("createSos returns 201 CREATED with dispatched SOS response")
	void createSos_ReturnsCreated() {
		SosRequest request = SosRequest.builder().name("Out of fuel alert").build();
		when(sosService.createSos(request)).thenReturn(sampleResponse);

		ResponseEntity<SosResponse> response = sosController.createSos(request);

		assertNotNull(response);
		assertEquals(HttpStatus.CREATED, response.getStatusCode());
		assertEquals("Out of fuel alert", response.getBody().getName());
		assertEquals(userId, request.getUserId());
	}

	@Test
	@DisplayName("getActiveSos returns 200 OK with active alerts")
	void getActiveSos_ReturnsOk() {
		when(sosService.getActiveSos(11.94, 108.45)).thenReturn(List.of(sampleResponse));

		ResponseEntity<List<SosResponse>> response = sosController.getActiveSos(11.94, 108.45);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals(1, response.getBody().size());
	}

	@Test
	@DisplayName("getSosById returns 200 OK with detailed SOS")
	void getSosById_ReturnsOk() {
		when(sosService.getSosById(sosId)).thenReturn(sampleResponse);

		ResponseEntity<SosResponse> response = sosController.getSosById(sosId);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals(sosId, response.getBody().getId());
	}
}

