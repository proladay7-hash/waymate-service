package com.waymate.notification;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for user notifications, unread counters, and delivery state.
 */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
@Tag(name = "Notifications & Alerts", description = "Endpoints for fetching and managing user alerts, chat notifications, and SOS warnings")
public class NotificationController {

	private final NotificationService notificationService;
	private final PushNotificationService pushNotificationService;

	public record PushTokenRequest(String token, String platform) {
	}

	/**
	 * Register the caller's phone for push notifications.
	 */
	@PostMapping("/push-token")
	@Operation(summary = "Register push device", description = "Links this phone to the signed-in user so notifications arrive when the app is closed. Requires a Bearer token.")
	public ResponseEntity<ApiResponse> registerPushToken(
		@AuthenticationPrincipal Jwt token,
		@RequestBody PushTokenRequest request
	) {
		pushNotificationService.registerToken(Rider.of(token), request.token(), request.platform());
		return ResponseEntity.ok(new ApiResponse(true, "Push notifications enabled"));
	}

	/**
	 * Stop push notifications on the caller's phone (called on sign-out).
	 */
	@PostMapping("/push-token/remove")
	@Operation(summary = "Unregister push device", description = "Stops push notifications on this phone. Requires a Bearer token.")
	public ResponseEntity<ApiResponse> removePushToken(
		@AuthenticationPrincipal Jwt token,
		@RequestBody PushTokenRequest request
	) {
		pushNotificationService.unregisterToken(Rider.of(token), request.token());
		return ResponseEntity.ok(new ApiResponse(true, "Push notifications disabled"));
	}

	/**
	 * Create a notification for the caller. Notifications for other riders are only created by the server.
	 */
	@PostMapping
	@Operation(summary = "Create notification", description = "Persists a notification in DB and returns the response.")
	public ResponseEntity<NotificationResponse> createNotification(@AuthenticationPrincipal Jwt token, @RequestBody NotificationRequest request) {
		Notification n = notificationService.createOwn(Rider.self(token, request.getUserId()), request);
		if (n == null) {
			return ResponseEntity.noContent().build();
		}
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(NotificationResponse.fromNotification(n));
	}

	/**
	 * Get all notifications for a user.
	 */
	@GetMapping
	@Operation(summary = "Get user notifications", description = "Fetches the notification feed for a user.")
	public ResponseEntity<List<NotificationResponse>> getUserNotifications(@AuthenticationPrincipal Jwt token, @RequestParam UUID userId) {
		return ResponseEntity.ok(notificationService.getUserNotifications(Rider.self(token, userId)));
	}

	/**
	 * Get unread notification count.
	 */
	@GetMapping("/unread-count")
	@Operation(summary = "Get unread count", description = "Returns the number of unread notifications for a user.")
	public ResponseEntity<Map<String, Long>> getUnreadCount(@AuthenticationPrincipal Jwt token, @RequestParam UUID userId) {
		long count = notificationService.getUnreadCount(Rider.self(token, userId));
		return ResponseEntity.ok(Map.of("unreadCount", count));
	}

	/**
	 * Mark a single notification as read.
	 */
	@PostMapping("/{id}/read")
	@Operation(summary = "Mark notification as read", description = "Updates isRead to true for a given notification.")
	public ResponseEntity<Notification> markAsRead(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
		return ResponseEntity.ok(notificationService.markAsRead(id, Rider.of(token)));
	}

	/**
	 * Mark all notifications as read for a user.
	 */
	@PostMapping("/read-all")
	@Operation(summary = "Mark all as read", description = "Marks all unread notifications as read for the user.")
	public ResponseEntity<ApiResponse> markAllAsRead(@AuthenticationPrincipal Jwt token, @RequestParam UUID userId) {
		notificationService.markAllAsRead(Rider.self(token, userId));
		return ResponseEntity.ok(new ApiResponse(true, "All notifications marked as read"));
	}
}
