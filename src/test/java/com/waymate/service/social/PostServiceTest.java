package com.waymate.service.social;

import com.waymate.service.common.RedisRateLimiterService;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.notification.NotificationRequested;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PostServiceTest {

	@Mock
	private PostRepository postRepository;

	@Mock
	private PostCommentRepository postCommentRepository;

	@Mock
	private ApplicationEventPublisher events;

	@Mock
	private RiderDirectory riders;

	@Mock
	private FriendshipService friendshipService;

	@Mock
	private RedisPostCounterService redisPostCounterService;

	@Mock
	private RedisFeedService redisFeedService;

	@Mock
	private RedisRateLimiterService redisRateLimiterService;

	@InjectMocks
	private PostService postService;

	private UUID authorId;
	private UUID postId;
	private Post samplePost;

	@BeforeEach
	void setUp() {
		authorId = UUID.randomUUID();
		postId = UUID.randomUUID();

		samplePost = Post.builder()
			.id(postId)
			.authorId(authorId)
			.authorName("Duc Hoang")
			.content("Great Sunday morning ride through Me Linh coffee road!")
			.mediaUrls(List.of("https://mega.nz/image1.jpg"))
			.likeCount(5L)
			.commentCount(2L)
			.likedByUserIds(new HashSet<>())
			.createdAt(Instant.now())
			.build();
	}

	@Test
	@DisplayName("getCommunityFeed delegates to RedisFeedService")
	void getCommunityFeed_Success() {
		when(redisFeedService.getCommunityFeed(0, 50, null)).thenReturn(List.of(samplePost));

		List<Post> feed = postService.getCommunityFeed();

		assertNotNull(feed);
		assertEquals(1, feed.size());
		assertEquals("Duc Hoang", feed.get(0).getAuthorName());
	}

	@Test
	@DisplayName("createPost applies rate limit, saves to the database and indexes to Redis feed")
	void createPost_Success() {
		doNothing().when(redisRateLimiterService).checkPostCreation(authorId);
		when(postRepository.save(any(Post.class))).thenAnswer(inv -> {
			Post p = inv.getArgument(0);
			p.setId(postId);
			return p;
		});
		doNothing().when(redisFeedService).addPostToFeed(any(Post.class));

		UUID friendId = UUID.randomUUID();
		when(friendshipService.getFriendIds(authorId)).thenReturn(List.of(friendId));

		Post created = postService.createPost(
			authorId,
			"Duc Hoang",
			"avatar.jpg",
			"Conquering Ma Pi Leng pass!",
			List.of("photo.jpg"),
			"trip-1",
			"Ha Giang"
		);

		assertNotNull(created);
		assertEquals("Conquering Ma Pi Leng pass!", created.getContent());
		verify(redisRateLimiterService).checkPostCreation(authorId);
		verify(postRepository).save(any(Post.class));
		verify(redisFeedService).addPostToFeed(any(Post.class));

		verify(events).publishEvent(argThat((Object event) -> event instanceof NotificationRequested n
			&& n.type().equals("POST_NEW") && n.recipients().getFirst().userId().equals(friendId)));
	}

	@Test
	@DisplayName("the author name comes from the account, not from the request")
	void createPost_IgnoresForgedName() {
		when(riders.findProfilesByIds(anyCollection())).thenReturn(List.of(User.builder().id(authorId).name("Real Name").build()));
		when(postRepository.save(any(Post.class))).thenAnswer(inv -> inv.getArgument(0));

		assertEquals("Real Name", postService.createPost(authorId, "WayMate Admin", null, "Hi", null, null, null).getAuthorName());
	}

	@Test
	@DisplayName("toggleLike checks rate limiter and returns updated post")
	void toggleLike_Success() {
		UUID likerId = UUID.randomUUID();
		doNothing().when(redisRateLimiterService).checkPostLike(likerId);
		when(redisPostCounterService.toggleLike(postId, likerId))
			.thenReturn(new RedisPostCounterService.ToggleLikeResult(true, 6L));
		doAnswer(inv -> {
			Post p = inv.getArgument(0);
			p.setLikeCount(6L);
			p.getLikedByUserIds().add(likerId);
			return null;
		}).when(redisPostCounterService).populateLiveCounters(any(Post.class), eq(likerId));
		when(postRepository.findById(postId)).thenReturn(Optional.of(samplePost));

		Post liked = postService.toggleLike(postId, likerId);

		assertNotNull(liked);
		assertEquals(6L, liked.getLikeCount());
		assertTrue(liked.getLikedByUserIds().contains(likerId));
		verify(redisRateLimiterService).checkPostLike(likerId);
	}

	private void verifyNotified(UUID recipient, String type) {
		verify(events).publishEvent(argThat((Object event) -> event instanceof NotificationRequested n
			&& n.recipients().getFirst().userId().equals(recipient) && n.type().equals(type) && n.referenceId().equals(postId.toString())));
	}

	@Test
	@DisplayName("a like by someone else notifies the author")
	void toggleLike_NotifiesAuthor() {
		UUID likerId = UUID.randomUUID();
		when(postRepository.findById(postId)).thenReturn(Optional.of(samplePost));
		when(redisPostCounterService.toggleLike(postId, likerId)).thenReturn(new RedisPostCounterService.ToggleLikeResult(true, 6L));

		postService.toggleLike(postId, likerId);

		verifyNotified(authorId, "POST_LIKE");
	}

	@Test
	@DisplayName("a comment by someone else notifies the author")
	void addComment_NotifiesAuthor() {
		when(postRepository.findById(postId)).thenReturn(Optional.of(samplePost));

		postService.addComment(postId, UUID.randomUUID(), "Lan", null, "Nice!");

		verifyNotified(authorId, "POST_COMMENT");
	}

	@Test
	@DisplayName("a share notifies the author, but not about their own share")
	void incrementShare_NotifiesOnlyForOthers() {
		when(postRepository.findById(postId)).thenReturn(Optional.of(samplePost));

		postService.incrementShare(postId, authorId);
		verifyNoInteractions(events);

		postService.incrementShare(postId, UUID.randomUUID());
		verifyNotified(authorId, "POST_SHARE");
	}

	@Test
	@DisplayName("liking a comment twice takes the like back, and only the first tap notifies")
	void toggleCommentLike() {
		UUID liker = UUID.randomUUID();
		PostComment comment = PostComment.builder().id(UUID.randomUUID()).postId(postId).authorId(authorId).content("Nice!").build();
		when(postCommentRepository.findByIdForUpdate(comment.getId())).thenReturn(Optional.of(comment));
		when(postCommentRepository.save(comment)).thenReturn(comment);

		assertEquals(1, postService.toggleCommentLike(comment.getId(), liker).getLikeCount());
		assertEquals(0, postService.toggleCommentLike(comment.getId(), liker).getLikeCount());
		verifyNotified(authorId, "COMMENT_LIKE");
	}
}
