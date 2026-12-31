package com.waymate.service.social;

import com.waymate.service.common.RedisRateLimiterService;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.notification.NotificationRequested.Recipient;
import com.waymate.service.notification.NotificationRequested;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service managing rider community social posts, likes, comments, and media sharing.
 * Backed by Redis fast in-memory counters, Write-behind async persistence, ZSET feed index,
 * and anti-spam rate limiting.
 *
 * <p>Methods that write one row and then change Redis have no {@code @Transactional}: the row is committed by the
 * repository itself, so Redis never counts a comment that was rolled back, and the live counters that are copied
 * into a returned post are never written to the database by accident.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PostService {

	private final PostRepository postRepository;
	private final PostCommentRepository postCommentRepository;
	private final ApplicationEventPublisher events;
	private final RiderDirectory riders;
	private final FriendshipService friendshipService;
	private final RedisPostCounterService redisPostCounterService;
	private final RedisFeedService redisFeedService;
	private final RedisRateLimiterService redisRateLimiterService;

	/**
	 * Get all active posts for the community feed using Redis ZSET (ZREVRANGE).
	 */
	public List<Post> getCommunityFeed() {
		return getCommunityFeed(0, 50, null);
	}

	public List<Post> getCommunityFeed(int page, int size, UUID viewerUserId) {
		return redisFeedService.getCommunityFeed(page, size, viewerUserId);
	}

	/**
	 * Get all posts created by a specific rider using Redis author feed ZSET.
	 */
	public List<Post> getPostsByAuthor(UUID authorId) {
		return getPostsByAuthor(authorId, 0, 50, null);
	}

	public List<Post> getPostsByAuthor(UUID authorId, int page, int size, UUID viewerUserId) {
		return redisFeedService.getUserFeed(authorId, page, size, viewerUserId);
	}

	/**
	 * Publish a new social ride post.
	 * Rate limited via Redis and indexed to feed ZSET.
	 */
	public Post createPost(UUID authorId, String authorName, String authorAvatar, String content,
	                       List<String> mediaUrls, String tripId, String locationName) {
		// Rate limiting: max 5 posts per minute
		redisRateLimiterService.checkPostCreation(authorId);
		if (authorId == null) {
			throw new IllegalArgumentException("authorId is required");
		}
		if ((content == null || content.isBlank()) && (mediaUrls == null || mediaUrls.isEmpty()) && tripId == null) {
			throw new IllegalArgumentException("A post needs text, media or a trip");
		}

		User author = actor(authorId);
		Post post = Post.builder()
			.authorId(authorId)
			.authorName(displayName(author, authorName))
			.authorAvatar(displayAvatar(author, authorAvatar))
			.content(content)
			.mediaUrls(mediaUrls != null ? mediaUrls : new ArrayList<>())
			.tripId(tripId)
			.locationName(locationName)
			.likeCount(0L)
			.commentCount(0L)
			.shareCount(0L)
			.likedByUserIds(new HashSet<>())
			.build();

		Post saved = postRepository.save(post);

		// Index into Redis Sorted Set (ZSET) with creation timestamp as score
		redisFeedService.addPostToFeed(saved);
		log.info("Published post {} by user {}", saved.getId(), authorId);
		notifyFriends(saved);

		return saved;
	}

	/** Tells the author's friends about the new post. */
	private void notifyFriends(Post post) {
		try {
			String author = nameOr(post.getAuthorName());
			String body = preview(post.getContent(), "📷 Shared new photos");
			List<Recipient> friends = friendshipService.getFriendIds(post.getAuthorId()).stream()
				.map(friendId -> new Recipient(friendId, body, null))
				.toList();
			events.publishEvent(new NotificationRequested("POST_NEW", author + " shared a new post 🏍️", body,
				post.getAuthorId(), author, post.getAuthorAvatar(), post.getId().toString(), friends));
		} catch (Exception e) {
			log.warn("Post {} was published but friends could not be notified", post.getId(), e);
		}
	}

	/** Sent after the commit, see {@link NotificationRequested}. A failure never undoes the action that caused it. */
	private void notifyRider(UUID recipientId, String title, String content, String type,
	                         UUID actorId, String actorName, String actorAvatar, UUID postId) {
		if (recipientId == null || recipientId.equals(actorId)) {
			return;
		}
		events.publishEvent(NotificationRequested.forRider(recipientId, title, content, type, actorId, actorName, actorAvatar,
			postId != null ? postId.toString() : null));
	}

	private User actor(UUID userId) {
		if (userId == null) {
			return null;
		}
		return riders.findProfilesByIds(List.of(userId)).stream().findFirst().orElse(null);
	}

	/** The name on the account wins over the one in the request, so nobody can write under another name. */
	private static String displayName(User account, String requested) {
		return account != null && account.getName() != null ? account.getName() : requested;
	}

	private static String displayAvatar(User account, String requested) {
		return account != null && account.getAvatar() != null ? account.getAvatar() : requested;
	}

	private static String nameOr(String name) {
		return name != null && !name.isBlank() ? name : "A rider";
	}

	private static String nameOf(User user) {
		return nameOr(user != null ? user.getName() : null);
	}

	private static String avatarOf(User user) {
		return user != null ? user.getAvatar() : null;
	}

	private static String preview(String text, String fallback) {
		if (text == null || text.isBlank()) {
			return fallback;
		}
		return text.length() > 60 ? text.substring(0, 57) + "..." : text;
	}

	/**
	 * Toggle Like/Unlike on a post.
	 * Utilizes Redis Set (SADD/SREM) and atomic INCR/DECR with 60-second Write-Behind,
	 * protected by Redis Rate Limiter.
	 */
	public Post toggleLike(UUID postId, UUID userId) {
		// Rate limiting: max 60 likes per minute
		redisRateLimiterService.checkPostLike(userId);

		Post post = postRepository.findById(postId)
			.orElseThrow(() -> new IllegalArgumentException("Post not found with id: " + postId));

		// Execute atomic toggle on Redis RAM
		RedisPostCounterService.ToggleLikeResult result = redisPostCounterService.toggleLike(postId, userId);

		// Notify post author if newly liked and not self
		if (result.isLiked() && !userId.equals(post.getAuthorId())) {
			User liker = actor(userId);
			notifyRider(post.getAuthorId(), nameOf(liker) + " liked your post ❤️", nameOf(liker) + " reacted to your ride story.",
				"POST_LIKE", userId, nameOf(liker), avatarOf(liker), postId);
		}

		// Return post populated with live in-memory Redis counters
		redisPostCounterService.populateLiveCounters(post, userId);
		return post;
	}

	/**
	 * Add a comment or reply to a post.
	 * Increments comment count atomically via Redis and checks rate limits.
	 */
	public PostComment addComment(
		UUID postId,
		UUID authorId,
		String authorName,
		String authorAvatar,
		String content,
		UUID parentId,
		UUID rootCommentId,
		UUID replyToUserId,
		String replyToUserName
	) {
		// Rate limiting: max 20 comments per minute
		redisRateLimiterService.checkPostComment(authorId);

		Post post = postRepository.findById(postId)
			.orElseThrow(() -> new IllegalArgumentException("Post not found with id: " + postId));

		UUID actualRootCommentId = rootCommentId;
		if (parentId != null && actualRootCommentId == null) {
			PostComment parent = postCommentRepository.findById(parentId).orElse(null);
			if (parent != null) {
				actualRootCommentId = parent.getRootCommentId() != null ? parent.getRootCommentId() : parent.getId();
				if (replyToUserId == null) {
					replyToUserId = parent.getAuthorId();
				}
				if (replyToUserName == null) {
					replyToUserName = parent.getAuthorName();
				}
			}
		}

		User author = actor(authorId);
		String name = displayName(author, authorName);
		String avatar = displayAvatar(author, authorAvatar);
		PostComment comment = PostComment.builder()
			.postId(postId)
			.authorId(authorId)
			.authorName(name)
			.authorAvatar(avatar)
			.content(content)
			.parentId(parentId)
			.rootCommentId(actualRootCommentId)
			.replyToUserId(replyToUserId)
			.replyToUserName(replyToUserName)
			.likeCount(0L)
			.likedByUserIds(new HashSet<>())
			.build();

		PostComment savedComment = postCommentRepository.save(comment);

		// Atomically increment comment counter in Redis RAM (flushed periodically by Write-Behind worker)
		redisPostCounterService.incrementComment(postId);

		String quote = nameOr(name) + ": \"" + preview(content, "…") + "\"";
		notifyRider(replyToUserId, nameOr(name) + " replied to your comment 💬", quote,
			"POST_REPLY", authorId, name, avatar, postId);
		// The post author gets one notification, not two, when they are also the person being replied to.
		if (post.getAuthorId() != null && !post.getAuthorId().equals(replyToUserId)) {
			notifyRider(post.getAuthorId(), nameOr(name) + " commented on your post 💬", quote,
				"POST_COMMENT", authorId, name, avatar, postId);
		}

		return savedComment;
	}

	/**
	 * Overload for backward compatibility.
	 */
	public PostComment addComment(UUID postId, UUID authorId, String authorName, String authorAvatar, String content) {
		return addComment(postId, authorId, authorName, authorAvatar, content, null, null, null, null);
	}

	/**
	 * Toggle like/unlike on a comment.
	 */
	@Transactional
	public PostComment toggleCommentLike(UUID commentId, UUID userId) {
		PostComment comment = postCommentRepository.findByIdForUpdate(commentId)
			.orElseThrow(() -> new IllegalArgumentException("Comment not found with id: " + commentId));

		boolean liked = comment.getLikedByUserIds().add(userId);
		if (!liked) {
			comment.getLikedByUserIds().remove(userId);
		}
		comment.setLikeCount((long) comment.getLikedByUserIds().size());
		if (liked && !userId.equals(comment.getAuthorId())) {
			User liker = actor(userId);
			notifyRider(comment.getAuthorId(), nameOf(liker) + " liked your comment ❤️", nameOf(liker) + " reacted to your comment.",
				"COMMENT_LIKE", userId, nameOf(liker), avatarOf(liker), comment.getPostId());
		}
		return postCommentRepository.save(comment);
	}

	/**
	 * Get all comments for a post.
	 */
	public List<PostComment> getComments(UUID postId) {
		return postCommentRepository.findCommentsByPostId(postId);
	}

	/**
	 * Increment share count atomically on Redis and notify author.
	 *
	 * @param userId who shared the post, or {@code null} when unknown
	 */
	public Post incrementShare(UUID postId, UUID userId) {
		Post post = postRepository.findById(postId)
			.orElseThrow(() -> new IllegalArgumentException("Post not found with id: " + postId));

		redisPostCounterService.incrementShare(postId);

		if (userId == null || !userId.equals(post.getAuthorId())) {
			User sharer = actor(userId);
			notifyRider(post.getAuthorId(), "Your post was shared! 🚀", nameOf(sharer) + " shared your ride post with the community",
				"POST_SHARE", userId, nameOf(sharer), avatarOf(sharer), postId);
		}

		redisPostCounterService.populateLiveCounters(post, userId);
		return post;
	}
}
