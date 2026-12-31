package com.waymate.service.identity;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * One-time codes for password recovery. Codes live in Redis so any server instance can verify them and they
 * expire by themselves; if Redis is down the code is kept in this instance's memory instead.
 * A code is discarded after {@value #MAX_ATTEMPTS} wrong guesses.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OtpService {

	public static final Duration TTL = Duration.ofSeconds(60);
	private static final int MAX_ATTEMPTS = 5;
	private static final String CODE_KEY = "otp:reset:";
	private static final String ATTEMPTS_KEY = "otp:attempts:";

	private final StringRedisTemplate redisTemplate;
	private final SecureRandom random = new SecureRandom();
	private final Map<String, LocalCode> localCodes = new ConcurrentHashMap<>();

	private record LocalCode(String code, int attempts, Instant expiresAt) {
	}

	/** Creates a new 6-digit code, replacing any previous one. */
	public String issue(String email) {
		String code = String.valueOf(100_000 + random.nextInt(900_000));
		localCodes.remove(email);
		try {
			redisTemplate.opsForValue().set(CODE_KEY + email, code, TTL);
			redisTemplate.delete(ATTEMPTS_KEY + email);
		} catch (Exception e) {
			log.warn("Redis unavailable, keeping the reset code in memory: {}", e.getMessage());
			localCodes.put(email, new LocalCode(code, 0, Instant.now().plus(TTL)));
		}
		return code;
	}

	/** @throws IllegalArgumentException with a user-facing message when the code is not acceptable */
	public void verify(String email, String submitted) {
		String expected = find(email);
		if (expected == null) {
			throw new IllegalArgumentException("Verification code has expired (valid for 1 minute) or was already used. Please request a new code.");
		}
		if (!expected.equals(submitted != null ? submitted.trim() : "")) {
			if (registerFailure(email) >= MAX_ATTEMPTS) {
				invalidate(email);
				throw new IllegalArgumentException("Too many incorrect attempts. Please request a new code.");
			}
			throw new IllegalArgumentException("Invalid 6-digit verification code. Please check your email and try again.");
		}
	}

	public void invalidate(String email) {
		localCodes.remove(email);
		try {
			redisTemplate.delete(CODE_KEY + email);
			redisTemplate.delete(ATTEMPTS_KEY + email);
		} catch (Exception e) {
			log.warn("Could not remove the reset code from Redis: {}", e.getMessage());
		}
	}

	private String find(String email) {
		LocalCode local = localCodes.get(email);
		if (local != null) {
			if (Instant.now().isBefore(local.expiresAt())) {
				return local.code();
			}
			localCodes.remove(email);
		}
		try {
			return redisTemplate.opsForValue().get(CODE_KEY + email);
		} catch (Exception e) {
			log.warn("Could not read the reset code from Redis: {}", e.getMessage());
			return null;
		}
	}

	private long registerFailure(String email) {
		LocalCode local = localCodes.computeIfPresent(email,
			(key, value) -> new LocalCode(value.code(), value.attempts() + 1, value.expiresAt()));
		if (local != null) {
			return local.attempts();
		}
		try {
			Long attempts = redisTemplate.opsForValue().increment(ATTEMPTS_KEY + email);
			redisTemplate.expire(ATTEMPTS_KEY + email, TTL);
			return attempts != null ? attempts : MAX_ATTEMPTS;
		} catch (Exception e) {
			// Fail closed: without a counter the code could be guessed by brute force.
			log.warn("Could not count failed attempts: {}", e.getMessage());
			return MAX_ATTEMPTS;
		}
	}
}
