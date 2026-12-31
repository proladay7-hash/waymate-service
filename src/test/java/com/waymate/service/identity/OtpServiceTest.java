package com.waymate.service.identity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Runs with Redis down, which exercises the in-memory fallback. */
class OtpServiceTest {

	private static final String EMAIL = "rider@example.com";

	private final OtpService otpService = new OtpService(brokenRedis());

	private static StringRedisTemplate brokenRedis() {
		StringRedisTemplate redis = mock(StringRedisTemplate.class);
		when(redis.opsForValue()).thenThrow(new QueryTimeoutException("down"));
		return redis;
	}

	@Test
	@DisplayName("a correct code is accepted until it is invalidated")
	void correctCode() {
		String code = otpService.issue(EMAIL);

		assertTrue(code.matches("\\d{6}"));
		assertDoesNotThrow(() -> otpService.verify(EMAIL, code));
		otpService.invalidate(EMAIL);
		assertThrows(IllegalArgumentException.class, () -> otpService.verify(EMAIL, code));
	}

	@Test
	@DisplayName("five wrong guesses burn the code")
	void bruteForceIsStopped() {
		String code = otpService.issue(EMAIL);

		for (int i = 0; i < 5; i++) {
			assertThrows(IllegalArgumentException.class, () -> otpService.verify(EMAIL, "000000"));
		}
		assertThrows(IllegalArgumentException.class, () -> otpService.verify(EMAIL, code));
	}
}
