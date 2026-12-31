package com.waymate.service.identity;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

	private JwtService jwtService;
	private User sampleUser;
	private UUID userId;

	@BeforeEach
	void setUp() {
		jwtService = new JwtService();
		ReflectionTestUtils.setField(jwtService, "secretKeyString", "WaymateSuperSecretKeyForJwtAuthenticationAdventureRideHub2026ExtraLongSecureKey!");
		ReflectionTestUtils.setField(jwtService, "jwtExpirationMs", 86400000L);

		userId = UUID.randomUUID();
		sampleUser = User.builder()
			.id(userId)
			.name("Test Rider")
			.email("rider@waymate.com")
			.role(Role.USER.name())
			.avatar("avatar.jpg")
			.build();
	}

	@Test
	@DisplayName("generateToken produces valid non-empty signed JWT token")
	void generateToken_Success() {
		String token = jwtService.generateToken(sampleUser);

		assertNotNull(token);
		assertFalse(token.isBlank());
		assertTrue(token.split("\\.").length == 3);
	}

	@Test
	@DisplayName("extractEmail accurately retrieves email subject from token")
	void extractEmail_Success() {
		String token = jwtService.generateToken(sampleUser);

		String extractedEmail = jwtService.extractEmail(token);

		assertEquals("rider@waymate.com", extractedEmail);
	}

	@Test
	@DisplayName("extractUserId accurately retrieves user id claim from token")
	void extractUserId_Success() {
		String token = jwtService.generateToken(sampleUser);

		String extractedId = jwtService.extractUserId(token);

		assertEquals(userId.toString(), extractedId);
	}

	@Test
	@DisplayName("validateToken returns true for fresh valid token")
	void validateToken_Valid() {
		String token = jwtService.generateToken(sampleUser);

		boolean isValid = jwtService.validateToken(token);

		assertTrue(isValid);
	}

	@Test
	@DisplayName("validateToken returns false for corrupted or malformed token")
	void validateToken_Invalid() {
		boolean isValid = jwtService.validateToken("corrupted.jwt.token");

		assertFalse(isValid);
	}

	@Test
	@DisplayName("the published example key is replaced, so tokens signed with it are worthless")
	void publicSecret_IsReplaced() {
		String published = "WaymateSecretKeyForJwtAuthenticationAdventureRideHub2026!";
		JwtService attacker = new JwtService();
		ReflectionTestUtils.setField(attacker, "secretKeyString", published);
		ReflectionTestUtils.setField(attacker, "jwtExpirationMs", 86400000L);
		ReflectionTestUtils.setField(jwtService, "secretKeyString", published);
		jwtService.replacePublicSecret();

		assertFalse(jwtService.validateToken(attacker.generateToken(sampleUser)));
		assertTrue(jwtService.validateToken(jwtService.generateToken(sampleUser)));
	}
}
