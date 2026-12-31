package com.waymate.service.social;

import com.waymate.service.common.RequestUrls;
import com.waymate.service.identity.CurrentUserService;
import com.waymate.service.media.MediaUploadResponse;
import com.waymate.service.media.MegaStorageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST controller for community social posts, likes, comments, and sharing.
 */
@RestController
@RequestMapping("/api/v1/posts")
@RequiredArgsConstructor
@Tag(name = "Community Social Posts", description = "Social media endpoints for ride posts, photo/video sharing, likes, and comments")
public class PostController {

	private final PostService postService;
	private final MegaStorageService megaStorageService;
	private final CurrentUserService currentUser;

	@Data @NoArgsConstructor @AllArgsConstructor @Builder
	public static class CreatePostRequest {
		private UUID authorId;
		private String authorName;
		private String authorAvatar;
		private String content;
		private List<String> mediaUrls;
		private String tripId;
		private String locationName;
	}

	@Data @NoArgsConstructor @AllArgsConstructor @Builder
	public static class ToggleLikeRequest {
		private UUID userId;
	}

	@Data @NoArgsConstructor @AllArgsConstructor @Builder
	public static class AddCommentRequest {
		private UUID authorId;
		private String authorName;
		private String authorAvatar;
		private String content;
		private UUID parentId;
		private UUID rootCommentId;
		private UUID replyToUserId;
		private String replyToUserName;
	}

	/**
	 * Get community feed posts.
	 * Powered by Redis ZSET (ZREVRANGE) with real-time in-memory counters.
	 */
	@GetMapping
	@Operation(summary = "Get community feed", description = "Returns active ride posts in reverse chronological order via Redis ZSET.")
	public ResponseEntity<List<Post>> getCommunityFeed(
		@RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "20") int size,
		@RequestParam(required = false) UUID viewerId
	) {
		return ResponseEntity.ok(postService.getCommunityFeed(page, size, currentUser.requireSelf(viewerId)));
	}

	/**
	 * Get posts by a specific user.
	 */
	@GetMapping("/user/{userId}")
	@Operation(summary = "Get user posts", description = "Returns all posts authored by a specific user via Redis ZSET.")
	public ResponseEntity<List<Post>> getUserPosts(
		@PathVariable UUID userId,
		@RequestParam(defaultValue = "0") int page,
		@RequestParam(defaultValue = "20") int size,
		@RequestParam(required = false) UUID viewerId
	) {
		return ResponseEntity.ok(postService.getPostsByAuthor(userId, page, size, currentUser.requireSelf(viewerId)));
	}

	/**
	 * Create a new social post.
	 */
	@PostMapping
	@Operation(summary = "Create post", description = "Publishes a new ride post with optional pictures, location, or trip.")
	public ResponseEntity<Post> createPost(@RequestBody CreatePostRequest request) {
		Post post = postService.createPost(
			currentUser.requireSelf(request.getAuthorId()),
			request.getAuthorName() != null ? request.getAuthorName() : "Rider",
			request.getAuthorAvatar(),
			request.getContent(),
			request.getMediaUrls(),
			request.getTripId(),
			request.getLocationName()
		);
		return ResponseEntity.status(HttpStatus.CREATED).body(post);
	}

	/**
	 * Create a new social post directly with uploaded media files (synced to Mega.nz).
	 */
	@PostMapping(value = "/with-media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@Operation(summary = "Create post with media files", description = "Uploads multiple images/videos to Mega.nz cloud storage and publishes the post.")
	public ResponseEntity<Post> createPostWithMedia(
		@RequestParam("authorId") UUID authorId,
		@RequestParam(value = "authorName", required = false) String authorName,
		@RequestParam(value = "authorAvatar", required = false) String authorAvatar,
		@RequestParam(value = "content", required = false) String content,
		@RequestParam(value = "tripId", required = false) String tripId,
		@RequestParam(value = "locationName", required = false) String locationName,
		@RequestParam(value = "files", required = false) List<MultipartFile> files,
		HttpServletRequest request
	) {
		UUID author = currentUser.requireSelf(authorId);
		List<String> mediaUrls = new ArrayList<>();
		if (files != null && !files.isEmpty()) {
			String baseUrl = RequestUrls.baseUrl(request);
			for (MultipartFile file : files) {
				if (!file.isEmpty()) {
					MediaUploadResponse uploaded = megaStorageService.uploadMedia(file, "POST", author);
					mediaUrls.add(baseUrl + "/api/v1/media/" + uploaded.getId());
				}
			}
		}

		Post post = postService.createPost(
			author,
			authorName != null ? authorName : "Rider",
			authorAvatar,
			content,
			mediaUrls,
			tripId,
			locationName
		);
		return ResponseEntity.status(HttpStatus.CREATED).body(post);
	}

	/**
	 * Toggle Like/Unlike on a post.
	 */
	@PostMapping("/{postId}/like")
	@Operation(summary = "Toggle like on post", description = "Likes or unlikes a post; updates likeCount accordingly.")
	public ResponseEntity<Post> toggleLike(@PathVariable UUID postId, @RequestBody ToggleLikeRequest request) {
		Post updated = postService.toggleLike(postId, currentUser.requireSelf(request.getUserId()));
		return ResponseEntity.ok(updated);
	}

	/**
	 * Get comments for a post.
	 */
	@GetMapping("/{postId}/comments")
	@Operation(summary = "Get post comments", description = "Returns all comments for a post.")
	public ResponseEntity<List<PostComment>> getComments(@PathVariable UUID postId) {
		return ResponseEntity.ok(postService.getComments(postId));
	}

	/**
	 * Add a comment or reply to a post.
	 */
	@PostMapping("/{postId}/comments")
	@Operation(summary = "Add comment", description = "Adds a new comment or reply to a post and increments comment count.")
	public ResponseEntity<PostComment> addComment(@PathVariable UUID postId, @RequestBody AddCommentRequest request) {
		PostComment comment = postService.addComment(
			postId,
			currentUser.requireSelf(request.getAuthorId()),
			request.getAuthorName() != null ? request.getAuthorName() : "Rider",
			request.getAuthorAvatar(),
			request.getContent(),
			request.getParentId(),
			request.getRootCommentId(),
			request.getReplyToUserId(),
			request.getReplyToUserName()
		);
		return ResponseEntity.status(HttpStatus.CREATED).body(comment);
	}

	/**
	 * Toggle Like/Unlike on a comment.
	 */
	@PostMapping("/{postId}/comments/{commentId}/like")
	@Operation(summary = "Toggle like on comment", description = "Likes or unlikes a comment.")
	public ResponseEntity<PostComment> toggleCommentLike(
		@PathVariable UUID postId,
		@PathVariable UUID commentId,
		@RequestBody ToggleLikeRequest request
	) {
		return ResponseEntity.ok(postService.toggleCommentLike(commentId, currentUser.requireSelf(request.getUserId())));
	}

	/**
	 * Increment share count.
	 */
	@PostMapping("/{postId}/share")
	@Operation(summary = "Share post", description = "Increments post share count.")
	public ResponseEntity<Post> sharePost(@PathVariable UUID postId, @RequestParam(required = false) UUID userId) {
		return ResponseEntity.ok(postService.incrementShare(postId, currentUser.requireSelf(userId)));
	}
}
