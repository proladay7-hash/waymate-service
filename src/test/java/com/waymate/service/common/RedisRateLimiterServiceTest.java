package com.waymate.service.common;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class RedisRateLimiterServiceTest {

	@Mock
	private StringRedisTemplate stringRedisTemplate;

	@InjectMocks
	private RedisRateLimiterService rateLimiterService;

	@Test
	@DisplayName("tryAcquire returns true when count is within maxRequests")
	void tryAcquire_WithinLimit_ReturnsTrue() {
		when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), any())).thenReturn(3L);

		boolean allowed = rateLimiterService.tryAcquire("post_create", "user-123", 5, 60);

		assertTrue(allowed);
	}

	@Test
	@DisplayName("tryAcquire counts and sets the expiry in one script")
	void tryAcquire_UsesAtomicScript() {
		when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), any())).thenReturn(1L);

		assertTrue(rateLimiterService.tryAcquire("post_create", "user-123", 5, 60));

		verify(stringRedisTemplate).execute(any(RedisScript.class), eq(List.of("rate:post_create:user-123")), eq("60"));
	}

	@Test
	@DisplayName("tryAcquire returns false when count exceeds limit")
	void tryAcquire_ExceedsLimit_ReturnsFalse() {
		when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), any())).thenReturn(6L);

		boolean allowed = rateLimiterService.tryAcquire("post_create", "user-123", 5, 60);

		assertFalse(allowed);
	}

	@Test
	@DisplayName("checkLimit throws RateLimitException when limit exceeded")
	void checkLimit_Exceeded_ThrowsRateLimitException() {
		when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), any())).thenReturn(10L);

		assertThrows(RateLimitException.class, () ->
			rateLimiterService.checkLimit("post_create", "user-123", 5, 60)
		);
	}

	@Test
	@DisplayName("tryAcquire returns true gracefully if Redis throws an exception")
	void tryAcquire_RedisError_FallbackTrue() {
		when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), any())).thenThrow(new RuntimeException("Redis connection timed out"));

		boolean allowed = rateLimiterService.tryAcquire("post_create", "user-123", 5, 60);

		assertTrue(allowed);
	}
}

