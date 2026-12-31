package com.waymate.service.garage;

import com.waymate.service.identity.CurrentUserService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CustomGarageControllerTest {

	@Mock
	private CustomGarageService customGarageService;

	@Mock
	private CurrentUserService currentUser;

	@InjectMocks
	private CustomGarageController customGarageController;

	private UUID userId;

	@BeforeEach
	void setUp() {
		userId = UUID.randomUUID();
	}

	@Test
	@DisplayName("drafts are free and read for the signed-in rider")
	void getUserDrafts_UsesSession() {
		when(currentUser.requireUserId()).thenReturn(userId);

		customGarageController.getUserDrafts();

		verify(customGarageService).getUserDrafts(userId);
	}

	@Test
	@DisplayName("getShopGears returns filtered gear list with 200 OK")
	void getShopGears_ReturnsOk() {
		ShopGear gear = ShopGear.builder().id("g-1").name("Brembo RCS19 Master Cylinder").category("BRAKE").build();
		when(customGarageService.getShopGears("BRAKE", "SPORTBIKE", "Brembo")).thenReturn(List.of(gear));

		ResponseEntity<List<ShopGear>> response = customGarageController.getShopGears("BRAKE", "SPORTBIKE", "Brembo");

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals(1, response.getBody().size());
		assertEquals("Brembo RCS19 Master Cylinder", response.getBody().get(0).getName());
	}

	@Test
	@DisplayName("a 3D model is sent with a long cache time, an unknown one is 404")
	void getModelFile() {
		ResponseEntity<Resource> model = customGarageController.getModelFile("yamaha-r3-v4.glb");

		assertEquals(HttpStatus.OK, model.getStatusCode());
		assertTrue(model.getHeaders().getCacheControl().contains("immutable"));
		assertEquals(HttpStatus.NOT_FOUND, customGarageController.getModelFile("no-such-bike.glb").getStatusCode());
	}
}