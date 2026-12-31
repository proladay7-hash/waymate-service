package com.waymate.service.identity;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Service for generating and validating JSON Web Tokens (JWT).
 * Configured with 1-day (24 hours) session expiration.
 */
@Service
@Slf4j
public class JwtService {

	private static final String DEFAULT_SECRET = "WaymateSecretKeyForJwtAuthenticationAdventureRideHub2026!";

	@Value("${waymate.jwt.secret:" + DEFAULT_SECRET + "}")
	private String secretKeyString;

	// 1 day expiration in milliseconds: 24 * 60 * 60 * 1000 = 86,400,000 ms
	@Value("${waymate.jwt.expiration-ms:86400000}")
	private long jwtExpirationMs;

	/** The rider a valid token belongs to and until when it is valid. */
	public record Session(UUID userId, Instant expiresAt) {
	}

	/**
	 * The default key is published in the source code, so anybody could sign a token for any rider with it.
	 * Without a private key each start uses a random one; the only drawback is that riders sign in again
	 * after a restart.
	 */
	@PostConstruct
	void replacePublicSecret() {
		if (secretKeyString.isBlank() || DEFAULT_SECRET.equals(secretKeyString)) {
			byte[] random = new byte[48];
			new SecureRandom().nextBytes(random);
			secretKeyString = Base64.getEncoder().encodeToString(random);
			log.warn("JWT_SECRET is missing or is the public example value: using a random key until the next restart. "
				+ "Set JWT_SECRET to a private random value (32+ characters) to keep riders signed in and to run several instances.");
		}
	}

	private SecretKey getSigningKey() {
		byte[] keyBytes = secretKeyString.getBytes(StandardCharsets.UTF_8);
		return Keys.hmacShaKeyFor(keyBytes);
	}

	/**
	 * Generates a signed JWT token for the user with 1-day expiration.
	 */
	public String generateToken(User user) {
		Date now = new Date();
		Date expiryDate = new Date(now.getTime() + jwtExpirationMs);

		return Jwts.builder()
			.subject(user.getEmail())
			.claim("id", user.getId())
			.claim("name", user.getName())
			.claim("role", user.getRole())
			.claim("avatar", user.getAvatar())
			.issuedAt(now)
			.expiration(expiryDate)
			.signWith(getSigningKey())
			.compact();
	}

	/**
	 * Extracts email (subject) from JWT token.
	 */
	public String extractEmail(String token) {
		return extractAllClaims(token).getSubject();
	}

	/**
	 * Extracts user ID from JWT token.
	 */
	public String extractUserId(String token) {
		Claims claims = extractAllClaims(token);
		return claims.get("id", String.class);
	}

	/**
	 * Validates JWT token signature and expiration.
	 */
	public boolean validateToken(String token) {
		return findSession(token).isPresent();
	}

	/** Empty when the token is expired, forged or carries no user id. */
	public Optional<Session> findSession(String token) {
		try {
			Claims claims = extractAllClaims(token);
			return Optional.of(new Session(UUID.fromString(claims.get("id", String.class)), claims.getExpiration().toInstant()));
		} catch (JwtException | IllegalArgumentException | NullPointerException e) {
			log.warn("Invalid or expired JWT token: {}", e.getMessage());
			return Optional.empty();
		}
	}

	/**
	 * Extracts all claims from a signed JWT token.
	 */
	public Claims extractAllClaims(String token) {
		return Jwts.parser()
			.verifyWith(getSigningKey())
			.build()
			.parseSignedClaims(token)
			.getPayload();
	}
}