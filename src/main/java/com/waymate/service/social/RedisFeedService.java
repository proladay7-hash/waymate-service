package com.waymate.service.social;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.stereotype.Service;

/**
 * Timeline service on Redis sorted sets: post ids are scored by creation time, so a page is a single
 * ZREVRANGE and the posts themselves are read with a single MGET.
 *
 * <p>A feed key is either complete or absent. It is built from the database on first use and new posts are only
 * added to a key that exists; otherwise the first post after a Redis restart would hide all older posts.
 */
@Service
@Slf4j
public class RedisFeedService {

	public static final String COMMUNITY_FEED_KEY = "community:feed:v2";
	public static final String USER_FEED_KEY_PREFIX = "user:feed:v2:";
	public static final String POST_CACHE_PREFIX = "post:cache:";
	public static final Duration POST_CACHE_TTL = Duration.ofHours(24);
	/** Feeds are rebuilt daily, which repairs any drift from the database. */
	private static final Duration FEED_TTL = Duration.ofHours(24);
	private static final int MAX_PAGE_SIZE = 100;

	private final StringRedisTemplate redisTemplate;
	private final PostRepository postRepository;
	private final RedisPostCounterService counterService;
	private final ObjectMapper objectMapper;

	public RedisFeedService(
		StringRedisTemplate redisTemplate,
		@Lazy PostRepository postRepository,
		RedisPostCounterService counterService,
		ObjectMapper objectMapper
	) {
		this.redisTemplate = redisTemplate;
		this.postRepository = postRepository;
		this.counterService = counterService;
		this.objectMapper = objectMapper;
	}

	/**
	 * Adds a newly published post to the community feed and to its author's feed.
	 */
	public void addPostToFeed(Post post) {
		if (post == null || post.getId() == null) {
			return;
		}
		try {
			cachePost(post);
			addIfFeedExists(COMMUNITY_FEED_KEY, post);
			if (post.getAuthorId() != null) {
				addIfFeedExists(USER_FEED_KEY_PREFIX + post.getAuthorId(), post);
			}
		} catch (Exception e) {
			log.error("Could not index post {} in the Redis feed", post.getId(), e);
		}
	}

	/**
	 * Community feed, newest first, with live counters and the viewer's like status.
	 */
	public List<Post> getCommunityFeed(int page, int size, UUID viewerUserId) {
		return readFeed(COMMUNITY_FEED_KEY, page, size, viewerUserId, postRepository::findAllActivePosts);
	}

	/**
	 * Posts of one author, newest first.
	 */
	public List<Post> getUserFeed(UUID authorId, int page, int size, UUID viewerUserId) {
		if (authorId == null) {
			return Collections.emptyList();
		}
		return readFeed(USER_FEED_KEY_PREFIX + authorId, page, size, viewerUserId, () -> postRepository.findPostsByAuthorId(authorId));
	}

	private List<Post> readFeed(String key, int page, int size, UUID viewerUserId, Supplier<List<Post>> database) {
		int pageSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
		long start = (long) Math.max(0, page) * pageSize;
		List<Post> posts;
		try {
			if (!Boolean.TRUE.equals(redisTemplate.hasKey(key))) {
				rebuildFeed(key, database.get());
			}
			Set<String> ids = redisTemplate.opsForZSet().reverseRange(key, start, start + pageSize - 1);
			posts = ids == null || ids.isEmpty() ? new ArrayList<>() : resolvePosts(ids);
		} catch (Exception e) {
			log.error("Redis feed {} unavailable, reading from the database", key, e);
			posts = database.get().stream().skip(start).limit(pageSize).collect(Collectors.toList());
		}
		counterService.populateLiveCounters(posts, viewerUserId);
		return posts;
	}

	private void rebuildFeed(String key, List<Post> posts) {
		if (posts == null || posts.isEmpty()) {
			return;
		}
		Set<TypedTuple<String>> entries = posts.stream()
			.filter(post -> post.getId() != null)
			.map(post -> TypedTuple.of(post.getId().toString(), scoreOf(post)))
			.collect(Collectors.toSet());
		redisTemplate.opsForZSet().add(key, entries);
		redisTemplate.expire(key, FEED_TTL);
		log.info("Built Redis feed {} with {} posts", key, entries.size());
	}

	private void addIfFeedExists(String key, Post post) {
		if (Boolean.TRUE.equals(redisTemplate.hasKey(key))) {
			redisTemplate.opsForZSet().add(key, post.getId().toString(), scoreOf(post));
		}
	}

	/** Reads posts in feed order: cache first, then one database query for everything that was missing. */
	private List<Post> resolvePosts(Collection<String> orderedIds) {
		List<String> ids = List.copyOf(orderedIds);
		List<String> cached = redisTemplate.opsForValue().multiGet(ids.stream().map(id -> POST_CACHE_PREFIX + id).toList());
		Map<String, Post> found = new HashMap<>();
		for (int i = 0; cached != null && i < ids.size(); i++) {
			String json = cached.get(i);
			if (json == null) {
				continue;
			}
			try {
				found.put(ids.get(i), objectMapper.readValue(json, Post.class));
			} catch (Exception e) {
				log.warn("Ignoring unreadable cached post {}: {}", ids.get(i), e.getMessage());
			}
		}

		List<UUID> missing = ids.stream().filter(id -> !found.containsKey(id)).map(UUID::fromString).toList();
		if (!missing.isEmpty()) {
			for (Post post : postRepository.findAllById(missing)) {
				if (Boolean.TRUE.equals(post.getIsDeleted())) {
					continue;
				}
				found.put(post.getId().toString(), post);
				cachePost(post);
			}
		}
		return ids.stream().map(found::get).filter(Objects::nonNull).collect(Collectors.toList());
	}

	private void cachePost(Post post) {
		try {
			redisTemplate.opsForValue().set(POST_CACHE_PREFIX + post.getId(), objectMapper.writeValueAsString(post), POST_CACHE_TTL);
		} catch (Exception e) {
			log.warn("Could not cache post {}: {}", post.getId(), e.getMessage());
		}
	}

	private static double scoreOf(Post post) {
		return (post.getCreatedAt() != null ? post.getCreatedAt() : Instant.now()).toEpochMilli();
	}
}
