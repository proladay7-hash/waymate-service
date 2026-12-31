package com.waymate.service.common;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.*;

class HealthControllerTest {

	private HealthController healthController;

	@BeforeEach
	void setUp() {
		healthController = new HealthController();
	}

	@Test
	@DisplayName("health endpoint returns UP status and 200 OK")
	void health_ReturnsUp() {
		ResponseEntity<Map<String, Object>> response = healthController.health();

		assertNotNull(response);
		assertEquals(200, response.getStatusCode().value());
		assertNotNull(response.getBody());
		assertEquals("UP", response.getBody().get("status"));
		assertEquals("waymate-service", response.getBody().get("service"));
	}

	@Test
	@DisplayName("hello endpoint returns ok status and greeting message")
	void hello_ReturnsGreeting() {
		ResponseEntity<Map<String, String>> response = healthController.hello();

		assertNotNull(response);
		assertEquals(200, response.getStatusCode().value());
		assertNotNull(response.getBody());
		assertEquals("ok", response.getBody().get("status"));
		assertTrue(response.getBody().get("message").contains("WayMate"));
	}
}

