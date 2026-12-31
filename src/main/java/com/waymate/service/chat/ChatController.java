package com.waymate.service.chat;

import com.waymate.service.common.RequestUrls;
import com.waymate.service.identity.CurrentUserService;
import com.waymate.service.media.MediaUploadResponse;
import com.waymate.service.media.MegaStorageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST controller for chat conversations, messages, group creation, and delivery statuses.
 */
@RestController
@RequestMapping("/api/v1/chat")
@RequiredArgsConstructor
@Tag(name = "Chat & Messaging", description = "Endpoints for 1-on-1 and Group chats, Message history & statuses")
public class ChatController {

	private final ChatService chatService;
	private final ChatWebSocketHandler chatWebSocketHandler;
	private final MegaStorageService megaStorageService;
	private final CurrentUserService currentUser;

	// Request DTOs
	@Data @NoArgsConstructor @AllArgsConstructor @Builder
	public static class CreateDirectChatRequest {
		private UUID currentUserId;
		private UUID otherUserId;
	}

	@Data @NoArgsConstructor @AllArgsConstructor @Builder
	public static class CreateGroupChatRequest {
		private UUID creatorId;
		private String name;
		private String avatar;
		private List<UUID> memberIds;
	}

	@Data @NoArgsConstructor @AllArgsConstructor @Builder
	public static class AddMembersRequest {
		private List<UUID> memberIds;
	}

	@Data @NoArgsConstructor @AllArgsConstructor @Builder
	public static class SendMessageRestRequest {
		private UUID roomId;
		private UUID senderId;
		private String senderName;
		private String senderAvatar;
		private String content;
		private String type; // TEXT, IMAGE, VIDEO, LOCATION, TRIP
		private String mediaUrl;
		private String metadataJson;
	}

	@Data @NoArgsConstructor @AllArgsConstructor @Builder
	public static class UpdateStatusRequest {
		private UUID userId;
		private String status; // DELIVERED, READ
	}

	/**
	 * Get all chat rooms for a user.
	 */
	@GetMapping("/rooms")
	@Operation(summary = "Get user chat rooms", description = "Returns all direct and group conversations for the user.")
	public ResponseEntity<List<ChatRoom>> getUserRooms(@RequestParam UUID userId) {
		List<ChatRoom> rooms = chatService.getUserRooms(currentUser.requireSelf(userId));
		return ResponseEntity.ok(rooms);
	}

	/**
	 * Get total unread chat messages count for a user across all rooms.
	 */
	@GetMapping("/unread-count")
	@Operation(summary = "Get total unread chat messages count for a user")
	public ResponseEntity<Map<String, Object>> getTotalUnreadCount(@RequestParam UUID userId) {
		long count = chatService.getTotalUnreadCount(currentUser.requireSelf(userId));
		return ResponseEntity.ok(Map.of("unreadCount", count));
	}

	/**
	 * Get or create 1-on-1 direct chat room.
	 */
	@PostMapping("/rooms/direct")
	@Operation(summary = "Create or get direct chat", description = "Finds existing direct chat between two users or creates a new one.")
	public ResponseEntity<ChatRoom> getOrCreateDirectRoom(@RequestBody CreateDirectChatRequest request) {
		ChatRoom room = chatService.getOrCreateDirectRoom(currentUser.requireSelf(request.getCurrentUserId()), request.getOtherUserId());
		return ResponseEntity.ok(room);
	}

	/**
	 * Create a multi-user group chat room.
	 */
	@PostMapping("/rooms/group")
	@Operation(summary = "Create group chat", description = "Creates a new multi-member group chat room like Messenger/Zalo.")
	public ResponseEntity<ChatRoom> createGroupRoom(@RequestBody CreateGroupChatRequest request) {
		ChatRoom room = chatService.createGroupRoom(
			currentUser.requireSelf(request.getCreatorId()),
			request.getName(),
			request.getAvatar(),
			request.getMemberIds()
		);
		return ResponseEntity.status(HttpStatus.CREATED).body(room);
	}

	/**
	 * Add member(s) to a group.
	 */
	@PostMapping("/rooms/{roomId}/members")
	@Operation(summary = "Add members to group", description = "Adds new member(s) to an existing group chat room.")
	public ResponseEntity<ChatRoom> addMembers(@PathVariable UUID roomId, @RequestBody AddMembersRequest request) {
		ChatRoom room = chatService.addMembersToGroup(roomId, request.getMemberIds(), currentUser.requireUserId());
		return ResponseEntity.ok(room);
	}

	/**
	 * Get message history for a chat room.
	 */
	@GetMapping("/rooms/{roomId}/messages")
	@Operation(summary = "Get room messages", description = "Fetches message thread history for a chat room.")
	public ResponseEntity<List<Message>> getRoomMessages(@PathVariable UUID roomId) {
		List<Message> messages = chatService.getRoomMessages(roomId, currentUser.requireUserId());
		return ResponseEntity.ok(messages);
	}

	/**
	 * Send a message via REST (fallback or initial dispatch).
	 */
	@PostMapping("/rooms/{roomId}/messages")
	@Operation(summary = "Send message (REST)", description = "Sends and persists a chat message; checks for @WayMate tag.")
	public ResponseEntity<Message> sendMessage(@PathVariable UUID roomId, @RequestBody SendMessageRestRequest request) {
		Message saved = chatService.sendMessage(currentUser.requireSelf(request.getSenderId()), Message.builder()
			.roomId(roomId)
			.content(request.getContent())
			.type(request.getType())
			.mediaUrl(request.getMediaUrl())
			.metadataJson(request.getMetadataJson())
			.build());
		chatWebSocketHandler.broadcastNewMessage(roomId, saved);
		return ResponseEntity.status(HttpStatus.CREATED).body(saved);
	}

	/**
	 * Update message status (DELIVERED or READ).
	 */
	@PostMapping("/messages/{messageId}/status")
	@Operation(summary = "Update message status", description = "Updates message delivery state (DELIVERED or READ).")
	public ResponseEntity<Message> updateStatus(@PathVariable UUID messageId, @RequestBody UpdateStatusRequest request) {
		Message updated = chatService.updateMessageStatus(messageId, request.getStatus(), currentUser.requireSelf(request.getUserId()));
		return ResponseEntity.ok(updated);
	}

	/**
	 * Upload an image or video to Mega.nz for a chat room and broadcast the message immediately.
	 */
	@PostMapping(value = "/rooms/{roomId}/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@Operation(summary = "Send media in chat", description = "Uploads an image or video to Mega.nz cloud storage and delivers it to the chat room.")
	public ResponseEntity<Message> uploadMediaMessage(
		@PathVariable UUID roomId,
		@RequestParam(value = "senderId", required = false) UUID senderId,
		@RequestParam(value = "content", required = false) String content,
		@RequestParam("file") MultipartFile file,
		HttpServletRequest request
	) {
		UUID sender = currentUser.requireSelf(senderId);
		// Checked before the upload, so that strangers cannot fill the storage.
		chatService.requireMember(roomId, sender);

		String detectedType = "IMAGE";
		if (file.getContentType() != null && file.getContentType().toLowerCase().startsWith("video")) {
			detectedType = "VIDEO";
		}

		MediaUploadResponse uploadRes = megaStorageService.uploadMedia(file, "CHAT", sender);
		String streamUrl = RequestUrls.baseUrl(request) + "/api/v1/media/" + uploadRes.getId();

		Message saved = chatService.sendMessage(sender, Message.builder()
			.roomId(roomId)
			.content(content != null ? content.trim() : "")
			.type(detectedType)
			.mediaUrl(streamUrl)
			.metadataJson("{\"megaUrl\":\"" + (uploadRes.getMegaPublicUrl() != null ? uploadRes.getMegaPublicUrl() : "") + "\"}")
			.build());
		chatWebSocketHandler.broadcastNewMessage(roomId, saved);
		return ResponseEntity.status(HttpStatus.CREATED).body(saved);
	}
}
