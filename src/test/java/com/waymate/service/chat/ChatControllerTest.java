package com.waymate.service.chat;

import com.waymate.service.agent.AiAgentBridgeService;
import com.waymate.service.common.ForbiddenException;
import com.waymate.service.identity.CurrentUserService;
import com.waymate.service.identity.TestLogin;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.media.MegaStorageService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatControllerTest {

	@Mock
	private ChatService chatService;

	@Mock
	private RiderDirectory riders;

	@Mock
	private AiAgentBridgeService aiAgentBridgeService;

	@Mock
	private ChatWebSocketHandler chatWebSocketHandler;

	@Mock
	private MegaStorageService megaStorageService;

	@Spy
	private CurrentUserService currentUser = new CurrentUserService(null);

	@InjectMocks
	private ChatController chatController;

	private UUID userId;
	private UUID otherUserId;
	private UUID roomId;
	private ChatRoom sampleRoom;
	private Message sampleMessage;

	@BeforeEach
	void setUp() {
		userId = UUID.randomUUID();
		TestLogin.as(userId);
		otherUserId = UUID.randomUUID();
		roomId = UUID.randomUUID();

		sampleRoom = ChatRoom.builder()
			.id(roomId)
			.name("Test Room")
			.type("DIRECT")
			.build();

		sampleMessage = Message.builder()
			.id(UUID.randomUUID())
			.roomId(roomId)
			.senderId(userId)
			.content("Test message")
			.type("TEXT")
			.build();
	}

	@Test
	@DisplayName("getUserRooms returns list of user conversations")
	void getUserRooms_ReturnsOk() {
		when(chatService.getUserRooms(userId)).thenReturn(List.of(sampleRoom));

		ResponseEntity<List<ChatRoom>> response = chatController.getUserRooms(userId);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals(1, response.getBody().size());
	}

	@Test
	@DisplayName("getOrCreateDirectRoom finds or creates 1-on-1 chatroom with 200 OK")
	void getOrCreateDirectRoom_ReturnsOk() {
		ChatController.CreateDirectChatRequest request = ChatController.CreateDirectChatRequest.builder()
			.currentUserId(userId)
			.otherUserId(otherUserId)
			.build();
		when(chatService.getOrCreateDirectRoom(userId, otherUserId)).thenReturn(sampleRoom);

		ResponseEntity<ChatRoom> response = chatController.getOrCreateDirectRoom(request);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals(roomId, response.getBody().getId());
	}

	@Test
	@DisplayName("createGroupRoom creates multi-user room with 201 CREATED")
	void createGroupRoom_ReturnsCreated() {
		ChatController.CreateGroupChatRequest request = ChatController.CreateGroupChatRequest.builder()
			.creatorId(userId)
			.name("Adventure Riders")
			.memberIds(List.of(otherUserId))
			.build();
		when(chatService.createGroupRoom(userId, "Adventure Riders", null, List.of(otherUserId)))
			.thenReturn(sampleRoom);

		ResponseEntity<ChatRoom> response = chatController.createGroupRoom(request);

		assertNotNull(response);
		assertEquals(HttpStatus.CREATED, response.getStatusCode());
	}

	@Test
	@DisplayName("getRoomMessages returns message history for a room")
	void getRoomMessages_ReturnsOk() {
		when(chatService.getRoomMessages(roomId, userId)).thenReturn(List.of(sampleMessage));

		ResponseEntity<List<Message>> response = chatController.getRoomMessages(roomId);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals(1, response.getBody().size());
	}

	@Test
	@DisplayName("sendMessage persists message, broadcasts via WS, and returns 201 CREATED")
	void sendMessage_ReturnsCreated() {
		ChatController.SendMessageRestRequest request = ChatController.SendMessageRestRequest.builder()
			.senderId(userId)
			.content("Test message")
			.type("TEXT")
			.build();

		when(chatService.sendMessage(eq(userId), any(Message.class))).thenReturn(sampleMessage);

		ResponseEntity<Message> response = chatController.sendMessage(roomId, request);

		assertNotNull(response);
		assertEquals(HttpStatus.CREATED, response.getStatusCode());
		verify(chatService).sendMessage(eq(userId), any(Message.class));
		verify(chatWebSocketHandler).broadcastNewMessage(eq(roomId), any(Message.class));
	}

	@Test
	@DisplayName("updateStatus updates status and returns 200 OK")
	void updateStatus_ReturnsOk() {
		UUID msgId = sampleMessage.getId();
		sampleMessage.setStatus("READ");
		ChatController.UpdateStatusRequest req = ChatController.UpdateStatusRequest.builder()
			.status("READ")
			.userId(userId)
			.build();
		when(chatService.updateMessageStatus(msgId, "READ", userId)).thenReturn(sampleMessage);

		ResponseEntity<Message> response = chatController.updateStatus(msgId, req);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals("READ", response.getBody().getStatus());
	}

	@Test
	@DisplayName("nobody can read or write chats as another rider")
	void otherRider_IsForbidden() {
		assertThrows(ForbiddenException.class, () -> chatController.getUserRooms(otherUserId));
		assertThrows(ForbiddenException.class, () -> chatController.sendMessage(roomId,
			ChatController.SendMessageRestRequest.builder().senderId(otherUserId).content("fake").build()));
		assertThrows(ForbiddenException.class, () -> chatController.createGroupRoom(
			ChatController.CreateGroupChatRequest.builder().creatorId(otherUserId).build()));
		verifyNoInteractions(chatService, chatWebSocketHandler);
	}
}
