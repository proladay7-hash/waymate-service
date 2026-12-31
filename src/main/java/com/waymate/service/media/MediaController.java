package com.waymate.service.media;

import com.waymate.service.common.ApiResponse;
import com.waymate.service.common.RateLimitException;
import com.waymate.service.common.RedisRateLimiterService;
import com.waymate.service.common.RequestUrls;
import com.waymate.service.identity.CurrentUserService;
import com.waymate.service.identity.UserResponse;
import com.waymate.service.identity.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST controller for Mega.nz cloud storage uploads and media streaming.
 * Handles user avatars, social post images/videos, and real-time chat attachments.
 */
@RestController
@RequestMapping("/api/v1/media")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Mega.nz Cloud Storage & Media", description = "Endpoints for uploading to Mega cloud storage and streaming images/videos")
public class MediaController {

	private final MegaStorageService megaStorageService;
	private final MediaFileRepository mediaFileRepository;
	private final UserService userService;
	private final RedisRateLimiterService rateLimiterService;
	private final CurrentUserService currentUser;

	/**
	 * Upload any media file (image/video/document) to Mega.nz cloud storage.
	 */
	@PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@Operation(summary = "Upload media file", description = "Uploads an image or video to Mega.nz cloud storage with instant local caching.")
	public ResponseEntity<MediaUploadResponse> upload(
		@RequestParam("file") MultipartFile file,
		@RequestParam(value = "category", required = false, defaultValue = "GENERAL") String category,
		@RequestParam(value = "userId", required = false) UUID userId,
		HttpServletRequest request
	) {
		UUID uploader = currentUser.requireSelf(userId);
		// Prevent rapid-fire spamming / too many requests
		rateLimiterService.checkMediaUpload(uploader);

		MediaUploadResponse response = megaStorageService.uploadMedia(file, category, uploader);
		// Attach absolute URL if needed
		String baseUrl = RequestUrls.baseUrl(request);
		response.setUrl(baseUrl + "/api/v1/media/" + response.getId());
		return ResponseEntity.status(HttpStatus.CREATED).body(response);
	}

	/**
	 * Dedicated endpoint to upload user profile avatar.
	 * Uploads image to Mega /Root/WayMate/avatars/, saves stream URL in the account, and returns updated UserResponse.
	 */
	@PostMapping(value = "/avatar/{userId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@Operation(summary = "Upload user avatar", description = "Uploads avatar picture to Mega.nz, updates the profile, and returns updated user.")
	public ResponseEntity<UserResponse> uploadAvatar(
		@PathVariable("userId") UUID userId,
		@RequestParam("file") MultipartFile file,
		HttpServletRequest request
	) {
		currentUser.requireSelf(userId);
		// Prevent rapid-fire spamming / too many requests
		rateLimiterService.checkMediaUpload(userId);

		MediaUploadResponse media = megaStorageService.uploadMedia(file, "AVATAR", userId);
		return ResponseEntity.ok(userService.updateAvatar(userId, RequestUrls.baseUrl(request) + "/api/v1/media/" + media.getId()));
	}

	/**
	 * Stream media file by ID with HTTP 206 Byte-Range support (for video seeking & high-speed image delivery).
	 */
	@GetMapping("/{mediaId}")
	@Operation(summary = "Stream media file", description = "Streams raw image/video binary bytes with HTTP 206 Byte-Range and Cache-Control headers.")
	public ResponseEntity<?> streamMedia(
		@PathVariable("mediaId") UUID mediaId,
		@RequestHeader HttpHeaders headers
	) {
		return megaStorageService.streamMedia(mediaId, headers);
	}

	/**
	 * Get metadata for a media file, including the official Mega.nz public link.
	 */
	@GetMapping("/{mediaId}/info")
	@Operation(summary = "Get media metadata", description = "Returns stored metadata for a file, including category, storage provider, and public Mega.nz link.")
	public ResponseEntity<MediaUploadResponse> getMediaInfo(
		@PathVariable("mediaId") UUID mediaId,
		HttpServletRequest request
	) {
		MediaFile media = mediaFileRepository.findById(mediaId)
			.orElseThrow(() -> new IllegalArgumentException("Media file not found: " + mediaId));

		String baseUrl = RequestUrls.baseUrl(request);
		return ResponseEntity.ok(MediaUploadResponse.fromEntity(media, baseUrl));
	}

	/**
	 * Check Mega.nz integration status and diagnostics.
	 */
	@GetMapping("/status")
	@Operation(summary = "Mega.nz storage status", description = "Checks whether Mega credentials, CLI tools, and cache directory are ready.")
	public ResponseEntity<Map<String, Object>> getStatus() {
		return ResponseEntity.ok(megaStorageService.getStorageStatus());
	}

	@ExceptionHandler(RateLimitException.class)
	public ResponseEntity<ApiResponse> handleRateLimit(RateLimitException ex) {
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
			.header("Retry-After", String.valueOf(ex.getRetryAfterSeconds()))
			.body(ApiResponse.builder().success(false).message(ex.getMessage()).build());
	}

	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<ApiResponse> handleIllegalArgument(IllegalArgumentException ex) {
		return ResponseEntity.badRequest().body(
			ApiResponse.builder().success(false).message(ex.getMessage()).build()
		);
	}
}
