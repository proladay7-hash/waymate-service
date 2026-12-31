package com.waymate.service.common;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/**
 * High-performance Redis-based Rate Limiter preventing spam on posts, comments, likes, and chat.
 * Counts requests in fixed windows in Redis, without querying the primary database.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RedisRateLimiterService {

	/**
	 * Increment and expiry run as one step. As two commands, a crash between them would leave a counter that
	 * never expires and block the user for good; the TTL check also repairs such keys.
	 */
	private static final RedisScript<Long> INCREMENT_WITH_EXPIRY = RedisScript.of("""
		local count = redis.call('INCR', KEYS[1])
		if redis.call('TTL', KEYS[1]) < 0 then
			redis.call('EXPIRE', KEYS[1], ARGV[1])
		end
		return count
		""", Long.class);

	private final StringRedisTemplate stringRedisTemplate;

	// Limits configuration: max requests per 60 seconds window
	public static final int LIMIT_POST_CREATE = 5;       // 5 posts / minute
	public static final int LIMIT_POST_LIKE = 60;        // 60 likes / minute
	public static final int LIMIT_POST_COMMENT = 20;     // 20 comments / minute
	public static final int LIMIT_CHAT_MESSAGE = 30;     // 30 messages / minute
	public static final int LIMIT_MEDIA_UPLOAD = 15;     // 15 uploads / minute per user
	public static final int WINDOW_SECONDS = 60;

	/**
	 * Tries to acquire rate limit slot. Returns true if within limit, false if exceeded.
	 */
	public boolean tryAcquire(String action, String userId, int maxRequests, int windowSeconds) {
		if (userId == null || userId.isBlank()) {
			return true;
		}

		String key = "rate:" + action + ":" + userId;
		try {
			Long currentCount = stringRedisTemplate.execute(INCREMENT_WITH_EXPIRY, List.of(key), String.valueOf(windowSeconds));
			return currentCount != null && currentCount <= maxRequests;
		} catch (Exception e) {
			log.warn("Redis rate limiter error for key {}: {}. Allowing request as fallback.", key, e.getMessage());
			return true;
		}
	}

	/**
	 * Checks rate limit and throws RateLimitException (HTTP 429) if exceeded.
	 */
	public void checkLimit(String action, String userId, int maxRequests, int windowSeconds) {
		if (userId == null || userId.isBlank()) {
			return;
		}

		String key = "rate:" + action + ":" + userId;
		if (!tryAcquire(action, userId, maxRequests, windowSeconds)) {
			long retryAfter = secondsUntilReset(key, windowSeconds);
			log.warn("Rate limit exceeded for action [{}] by user [{}]. Retry after {}s", action, userId, retryAfter);
			throw new RateLimitException(
				"Too many requests for " + action + ". You are allowed at most " + maxRequests + " requests per " + windowSeconds + " seconds.",
				retryAfter
			);
		}
	}

	private long secondsUntilReset(String key, int windowSeconds) {
		try {
			Long ttl = stringRedisTemplate.getExpire(key, TimeUnit.SECONDS);
			return ttl != null && ttl > 0 ? ttl : windowSeconds;
		} catch (Exception e) {
			log.debug("Could not read the TTL of {}: {}", key, e.getMessage());
			return windowSeconds;
		}
	}

	public void checkPostCreation(UUID userId) {
		if (userId != null) {
			checkLimit("create_post", userId.toString(), LIMIT_POST_CREATE, WINDOW_SECONDS);
		}
	}

	public void checkPostLike(UUID userId) {
		if (userId != null) {
			checkLimit("like_post", userId.toString(), LIMIT_POST_LIKE, WINDOW_SECONDS);
		}
	}

	public void checkPostComment(UUID userId) {
		if (userId != null) {
			checkLimit("comment_post", userId.toString(), LIMIT_POST_COMMENT, WINDOW_SECONDS);
		}
	}

	public boolean allowChatMessage(String userId) {
		return tryAcquire("chat_message", userId, LIMIT_CHAT_MESSAGE, WINDOW_SECONDS);
	}

	public void checkMediaUpload(UUID userId) {
		if (userId != null) {
			checkLimit("upload_media", userId.toString(), LIMIT_MEDIA_UPLOAD, WINDOW_SECONDS);
		}
	}
}
