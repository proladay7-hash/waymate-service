package com.waymate.service.social;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Live like / share / comment counters.
 *
 * <p>Counters change in Redis and are written to the database in batches every minute (write-behind). If Redis is
 * unreachable the change is applied to the database directly, so liking a post keeps working.
 */
@Service
@Slf4j
public class RedisPostCounterService {

	public static final String DIRTY_POSTS_SET = "posts:dirty_counters";

	/**
	 * Toggles the like and the counter as one step, so two quick taps cannot count twice.
	 * Returns the new count, encoded as {@code -count - 1} when the result is "not liked".
	 */
	private static final RedisScript<Long> TOGGLE_LIKE = RedisScript.of("""
		redis.call('SADD', KEYS[3], ARGV[2])
		if redis.call('SREM', KEYS[2], ARGV[1]) == 1 then
			local count = redis.call('DECR', KEYS[1])
			if count < 0 then
				redis.call('SET', KEYS[1], 0)
				count = 0
			end
			return -count - 1
		end
		redis.call('SADD', KEYS[2], ARGV[1])
		return redis.call('INCR', KEYS[1])
		""", Long.class);

	private final StringRedisTemplate redisTemplate;
	private final PostRepository postRepository;
	private final PostCounterStore store;

	public RedisPostCounterService(
		StringRedisTemplate redisTemplate,
		@Lazy PostRepository postRepository,
		@Lazy PostCounterStore store
	) {
		this.redisTemplate = redisTemplate;
		this.postRepository = postRepository;
		this.store = store;
	}

	@Data
	@Builder
	@NoArgsConstructor
	@AllArgsConstructor
	public static class ToggleLikeResult {
		private boolean liked;
		private long likeCount;
	}

	/**
	 * Like the post, or remove the like if the user already liked it.
	 */
	public ToggleLikeResult toggleLike(UUID postId, UUID userId) {
		if (postId == null || userId == null) {
			throw new IllegalArgumentException("postId and userId are required");
		}
		try {
			ensureCountersInitialized(postId);
			Long result = redisTemplate.execute(TOGGLE_LIKE,
				List.of(likesKey(postId), likedUsersKey(postId), DIRTY_POSTS_SET), userId.toString(), postId.toString());
			if (result != null) {
				boolean liked = result > 0;
				return new ToggleLikeResult(liked, liked ? result : -result - 1);
			}
		} catch (DataAccessException e) {
			log.warn("Redis unavailable, toggling the like in the database: {}", e.getMessage());
		}
		return toggleLikeInDatabase(postId, userId);
	}

	public long incrementShare(UUID postId) {
		return increment(postId, sharesKey(postId), 0, 1);
	}

	public long incrementComment(UUID postId) {
		return increment(postId, commentsKey(postId), 1, 0);
	}

	/**
	 * Merges live counters and the viewer's like status into one post.
	 */
	public void populateLiveCounters(Post post, UUID viewerUserId) {
		if (post != null) {
			populateLiveCounters(List.of(post), viewerUserId);
		}
	}

	/**
	 * Same for a whole page of posts, using two Redis round trips in total instead of four per post.
	 */
	public void populateLiveCounters(List<Post> posts, UUID viewerUserId) {
		if (posts == null) {
			return;
		}
		List<Post> valid = posts.stream().filter(post -> post != null && post.getId() != null).toList();
		if (valid.isEmpty()) {
			return;
		}
		try {
			List<String> keys = new ArrayList<>(valid.size() * 3);
			for (Post post : valid) {
				keys.add(likesKey(post.getId()));
				keys.add(sharesKey(post.getId()));
				keys.add(commentsKey(post.getId()));
			}
			List<String> values = redisTemplate.opsForValue().multiGet(keys);
			if (values == null || values.size() < keys.size()) {
				return;
			}
			List<Object> liked = viewerUserId == null ? List.of() : likedFlags(valid, viewerUserId.toString());

			for (int i = 0; i < valid.size(); i++) {
				Post post = valid.get(i);
				String likes = values.get(i * 3);
				if (likes == null) {
					continue; // Nothing live for this post: the stored values are the right ones.
				}
				post.setLikeCount(parse(likes, post.getLikeCount()));
				post.setShareCount(parse(values.get(i * 3 + 1), post.getShareCount()));
				post.setCommentCount(parse(values.get(i * 3 + 2), post.getCommentCount()));
				if (i < liked.size()) {
					setLikedByViewer(post, viewerUserId, Boolean.TRUE.equals(liked.get(i)));
				}
			}
		} catch (Exception e) {
			log.warn("Live counters unavailable, using stored values: {}", e.getMessage());
		}
	}

	/**
	 * Writes changed counters to the database once a minute.
	 */
	@Scheduled(fixedDelay = 60_000)
	public void flushDirtyCountersToDatabase() {
		Set<String> dirty;
		try {
			dirty = redisTemplate.opsForSet().members(DIRTY_POSTS_SET);
		} catch (Exception e) {
			log.warn("Counter flush skipped, Redis unavailable: {}", e.getMessage());
			return;
		}
		if (dirty == null || dirty.isEmpty()) {
			return;
		}
		int flushed = 0;
		for (String postId : dirty) {
			try {
				// Unmark first: a like arriving while we save marks the post again and is flushed next time.
				redisTemplate.opsForSet().remove(DIRTY_POSTS_SET, postId);
				flushPost(UUID.fromString(postId));
				flushed++;
			} catch (Exception e) {
				log.error("Could not flush counters of post {}", postId, e);
				markDirty(postId);
			}
		}
		log.info("Flushed counters of {}/{} posts", flushed, dirty.size());
	}

	private void flushPost(UUID postId) {
		List<String> values = redisTemplate.opsForValue().multiGet(
			List.of(likesKey(postId), sharesKey(postId), commentsKey(postId)));
		if (values == null || values.get(0) == null) {
			return; // Counters were evicted; keep what the database has.
		}
		Set<String> likedBy = redisTemplate.opsForSet().members(likedUsersKey(postId));
		store.save(postId, parse(values.get(0), 0L), parse(values.get(1), 0L), parse(values.get(2), 0L),
			likedBy == null ? Set.of() : likedBy.stream().map(UUID::fromString).collect(Collectors.toSet()));
	}

	private long increment(UUID postId, String key, int comments, int shares) {
		if (postId == null) {
			throw new IllegalArgumentException("postId is required");
		}
		try {
			ensureCountersInitialized(postId);
			Long value = redisTemplate.opsForValue().increment(key);
			markDirty(postId.toString());
			return value != null ? value : 1;
		} catch (DataAccessException e) {
			log.warn("Redis unavailable, updating the counter in the database: {}", e.getMessage());
			Post post = store.increment(postId, comments, shares);
			return comments > 0 ? post.getCommentCount() : post.getShareCount();
		}
	}

	private ToggleLikeResult toggleLikeInDatabase(UUID postId, UUID userId) {
		Post post = store.toggleLike(postId, userId);
		return new ToggleLikeResult(post.getLikedByUserIds().contains(userId), post.getLikeCount());
	}

	/** Copies the stored counters into Redis the first time a post is touched. */
	private void ensureCountersInitialized(UUID postId) {
		if (Boolean.TRUE.equals(redisTemplate.hasKey(likesKey(postId)))) {
			return;
		}
		postRepository.findById(postId).ifPresent(post -> {
			Collection<UUID> likedBy = post.getLikedByUserIds();
			if (likedBy != null && !likedBy.isEmpty()) {
				redisTemplate.opsForSet().add(likedUsersKey(postId), likedBy.stream().map(UUID::toString).toArray(String[]::new));
			}
			redisTemplate.opsForValue().setIfAbsent(sharesKey(postId), String.valueOf(orZero(post.getShareCount())));
			redisTemplate.opsForValue().setIfAbsent(commentsKey(postId), String.valueOf(orZero(post.getCommentCount())));
			// Last, because its presence means "initialised".
			redisTemplate.opsForValue().setIfAbsent(likesKey(postId), String.valueOf(orZero(post.getLikeCount())));
		});
	}

	private List<Object> likedFlags(List<Post> posts, String viewerId) {
		return redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
			byte[] viewer = viewerId.getBytes(StandardCharsets.UTF_8);
			posts.forEach(post -> connection.setCommands()
				.sIsMember(likedUsersKey(post.getId()).getBytes(StandardCharsets.UTF_8), viewer));
			return null;
		});
	}

	private void markDirty(String postId) {
		try {
			redisTemplate.opsForSet().add(DIRTY_POSTS_SET, postId);
		} catch (Exception e) {
			log.warn("Could not mark post {} for saving: {}", postId, e.getMessage());
		}
	}

	private static void setLikedByViewer(Post post, UUID viewerId, boolean liked) {
		Set<UUID> likedBy = post.getLikedByUserIds() != null ? new HashSet<>(post.getLikedByUserIds()) : new HashSet<>();
		if (liked) {
			likedBy.add(viewerId);
		} else {
			likedBy.remove(viewerId);
		}
		post.setLikedByUserIds(likedBy);
	}

	private static long parse(String value, Long fallback) {
		try {
			return value != null ? Long.parseLong(value) : orZero(fallback);
		} catch (NumberFormatException e) {
			return orZero(fallback);
		}
	}

	private static long orZero(Long value) {
		return value != null ? value : 0L;
	}

	private static String likesKey(UUID postId) {
		return "post:" + postId + ":likes";
	}

	private static String sharesKey(UUID postId) {
		return "post:" + postId + ":shares";
	}

	private static String commentsKey(UUID postId) {
		return "post:" + postId + ":comments";
	}

	private static String likedUsersKey(UUID postId) {
		return "post:" + postId + ":liked_users";
	}
}
