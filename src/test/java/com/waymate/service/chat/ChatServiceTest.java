package com.waymate.service.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.PairLock;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import java.time.Instant;
import java.util.*;
import java.util.HashSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

	@Mock
	private ChatRoomRepository chatRoomRepository;

	@Mock
	private MessageRepository messageRepository;

	@Mock
	private RiderDirectory riders;

	@Mock
	private PairLock pairLock;

	@Mock
	private StringRedisTemplate redisTemplate;

	@Mock
	private ListOperations<String, String> listOperations;

	@Mock
	private ObjectMapper objectMapper;

	@InjectMocks
	private ChatService chatService;

	private UUID user1Id;
	private UUID user2Id;
	private UUID roomId;
	private ChatRoom sampleDirectRoom;
	private Message sampleMessage;

	@BeforeEach
	void setUp() {
		user1Id = UUID.randomUUID();
		user2Id = UUID.randomUUID();
		roomId = UUID.randomUUID();

		sampleDirectRoom = ChatRoom.builder()
			.id(roomId)
			.name("Rider B")
			.type("DIRECT")
			.createdById(user1Id)
			.memberIds(new HashSet<>(List.of(user1Id, user2Id)))
			.createdAt(Instant.now())
			.build();

		sampleMessage = Message.builder()
			.id(UUID.randomUUID())
			.roomId(roomId)
			.senderId(user1Id)
			.senderName("Rider A")
			.content("Hello WayMate riders!")
			.type("TEXT")
			.status("SENT")
			.createdAt(Instant.now())
			.build();
	}

	private static MessageRepository.RoomUnread unread(UUID room, long count) {
		return new MessageRepository.RoomUnread() {
			@Override
			public UUID getRoomId() {
				return room;
			}

			@Override
			public long getUnread() {
				return count;
			}
		};
	}

	@Test
	@DisplayName("getUserRooms returns list of rooms with resolved metadata")
	void getUserRooms_Success() {
		when(chatRoomRepository.findRoomsByUserId(user1Id))
			.thenReturn(List.of(sampleDirectRoom));
		when(riders.findProfilesByIds(anyCollection()))
			.thenReturn(List.of(User.builder().id(user2Id).name("Rider B").avatar("avatar.jpg").build()));
		when(messageRepository.countUnreadPerRoom(user1Id)).thenReturn(List.of(unread(roomId, 2)));

		List<ChatRoom> rooms = chatService.getUserRooms(user1Id);

		assertNotNull(rooms);
		assertEquals(1, rooms.size());
		assertEquals("Rider B", rooms.get(0).getName());
		assertEquals(2, rooms.get(0).getUnreadCount());
	}

	@Test
	@DisplayName("getTotalUnreadCount adds up all rooms")
	void getTotalUnreadCount_Success() {
		when(messageRepository.countUnreadPerRoom(user1Id)).thenReturn(List.of(unread(roomId, 2), unread(UUID.randomUUID(), 3)));

		long count = chatService.getTotalUnreadCount(user1Id);

		assertEquals(5L, count);
	}

	@Test
	@DisplayName("getOrCreateDirectRoom returns existing room if found")
	void getOrCreateDirectRoom_ExistingFound() {
		when(chatRoomRepository.findByDirectKey(PairLock.key(user2Id, user1Id)))
			.thenReturn(Optional.of(sampleDirectRoom));
		when(riders.findProfilesByIds(anyCollection()))
			.thenReturn(List.of(User.builder().id(user2Id).name("Rider B").build()));

		ChatRoom room = chatService.getOrCreateDirectRoom(user1Id, user2Id);

		assertNotNull(room);
		assertEquals(roomId, room.getId());
		verify(chatRoomRepository, never()).save(any());
	}

	@Test
	@DisplayName("getOrCreateDirectRoom creates new room when none exists")
	void getOrCreateDirectRoom_NewRoomCreated() {
		when(chatRoomRepository.findByDirectKey(PairLock.key(user2Id, user1Id)))
			.thenReturn(Optional.empty());
		when(riders.findProfilesByIds(anyCollection()))
			.thenReturn(List.of(User.builder().id(user2Id).name("Rider B").avatar("b.jpg").build()));
		when(chatRoomRepository.save(any(ChatRoom.class))).thenAnswer(invocation -> invocation.getArgument(0));

		ChatRoom created = chatService.getOrCreateDirectRoom(user1Id, user2Id);

		assertNotNull(created);
		assertEquals("DIRECT", created.getType());
		assertTrue(created.getMemberIds().contains(user1Id));
		assertTrue(created.getMemberIds().contains(user2Id));
		verify(chatRoomRepository).save(any(ChatRoom.class));
	}

	@Test
	@DisplayName("createGroupRoom creates group with all members")
	void createGroupRoom_Success() {
		UUID user3Id = UUID.randomUUID();
		when(chatRoomRepository.save(any(ChatRoom.class))).thenAnswer(invocation -> invocation.getArgument(0));

		ChatRoom group = chatService.createGroupRoom(user1Id, "Vietnam Mototrip 2026", "group.jpg", List.of(user2Id, user3Id));

		assertNotNull(group);
		assertEquals("GROUP", group.getType());
		assertEquals("Vietnam Mototrip 2026", group.getName());
		assertEquals(3, group.getMemberIds().size());
	}

	@Test
	@DisplayName("addMembersToGroup appends new members without duplicates")
	void addMembersToGroup_Success() {
		UUID user3Id = UUID.randomUUID();
		sampleDirectRoom.setType("GROUP");
		when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(sampleDirectRoom));
		when(chatRoomRepository.findByIdForUpdate(roomId)).thenReturn(Optional.of(sampleDirectRoom));
		when(chatRoomRepository.save(any(ChatRoom.class))).thenAnswer(invocation -> invocation.getArgument(0));

		ChatRoom updated = chatService.addMembersToGroup(roomId, List.of(user2Id, user3Id), user1Id);

		assertNotNull(updated);
		assertTrue(updated.getMemberIds().contains(user3Id));
		assertEquals(3, updated.getMemberIds().size());
	}

	@Test
	@DisplayName("saveMessage stores the message and refreshes the room preview")
	void saveMessage_Success() {
		when(messageRepository.save(any(Message.class))).thenReturn(sampleMessage);
		when(redisTemplate.opsForList()).thenReturn(listOperations);

		Message saved = chatService.saveMessage(sampleMessage);

		assertEquals("Hello WayMate riders!", saved.getContent());
		assertTrue(sampleMessage.getReadByUserIds().contains(user1Id));
		verify(messageRepository).save(any(Message.class));
		verify(chatRoomRepository).updateLastMessage(eq(roomId), eq("Hello WayMate riders!"), eq("Rider A"), any(Instant.class));
	}

	@Test
	@DisplayName("saveMessage never creates a cached history that holds only the new message")
	void saveMessage_DoesNotCreatePartialHistory() throws Exception {
		when(messageRepository.save(any(Message.class))).thenReturn(sampleMessage);
		when(redisTemplate.opsForList()).thenReturn(listOperations);
		when(objectMapper.writeValueAsString(any())).thenReturn("{}");

		chatService.saveMessage(sampleMessage);

		verify(listOperations).rightPushIfPresent(anyString(), eq("{}"));
		verify(listOperations, never()).rightPush(anyString(), anyString());
	}

	@Test
	@DisplayName("previewOf describes media and trips instead of showing empty text")
	void previewOf_MediaTypes() {
		assertEquals("📷 [Photo]", ChatService.previewOf(Message.builder().type("IMAGE").build()));
		assertEquals("🎥 [Video]", ChatService.previewOf(Message.builder().type("VIDEO").build()));
		assertEquals("", ChatService.previewOf(Message.builder().type("TEXT").build()));
	}

	@Test
	@DisplayName("getRoomMessages returns the newest messages, oldest first")
	void getRoomMessages_FromDatabase() {
		when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(sampleDirectRoom));
		Message newer = Message.builder().id(UUID.randomUUID()).roomId(roomId).content("newer").build();
		when(redisTemplate.opsForList()).thenReturn(listOperations);
		when(messageRepository.findRecentMessagesByRoomId(roomId, ChatService.HISTORY_LIMIT)).thenReturn(List.of(newer, sampleMessage));

		List<Message> messages = chatService.getRoomMessages(roomId, user1Id);

		assertEquals(List.of(sampleMessage, newer), messages);
	}

	@Test
	@DisplayName("a late DELIVERED receipt does not overwrite READ, and the cached history is dropped")
	void updateMessageStatus_DeliveredAfterRead() {
		sampleMessage.setStatus("READ");
		when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(sampleDirectRoom));
		when(messageRepository.findByIdForUpdate(sampleMessage.getId())).thenReturn(Optional.of(sampleMessage));
		when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));

		assertEquals("READ", chatService.updateMessageStatus(sampleMessage.getId(), "DELIVERED", user2Id).getStatus());
		verify(redisTemplate).delete(contains(roomId.toString()));
	}

	@Test
	@DisplayName("updateMessageStatus sets status to READ and records reader id")
	void updateMessageStatus_Read() {
		UUID msgId = sampleMessage.getId();
		when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(sampleDirectRoom));
		when(messageRepository.findByIdForUpdate(msgId)).thenReturn(Optional.of(sampleMessage));
		when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));

		Message updated = chatService.updateMessageStatus(msgId, "READ", user2Id);

		assertEquals("READ", updated.getStatus());
		assertTrue(updated.getReadByUserIds().contains(user2Id));
	}

	@Test
	@DisplayName("getRoomMemberIds returns member string list")
	void getRoomMemberIds_Success() {
		when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(sampleDirectRoom));

		List<String> memberIds = chatService.getRoomMemberIds(roomId);

		assertNotNull(memberIds);
		assertEquals(2, memberIds.size());
	}

	@Test
	@DisplayName("riders outside a room can neither read it, write to it, join it nor add members")
	void nonMember_IsForbidden() {
		UUID stranger = UUID.randomUUID();
		when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(sampleDirectRoom));
		when(chatRoomRepository.findByIdForUpdate(roomId)).thenReturn(Optional.of(sampleDirectRoom));
		Message draft = Message.builder().roomId(roomId).content("spam").build();

		assertThrows(ForbiddenException.class, () -> chatService.getRoomMessages(roomId, stranger));
		assertThrows(ForbiddenException.class, () -> chatService.sendMessage(stranger, draft));
		assertThrows(ForbiddenException.class, () -> chatService.requireMember(roomId, stranger));
		assertThrows(ForbiddenException.class, () -> chatService.addMembersToGroup(roomId, List.of(stranger), stranger));
		verify(messageRepository, never()).save(any());
	}

	@Test
	@DisplayName("sendMessage uses the account's name and never the assistant's message type")
	void sendMessage_IgnoresForgedIdentity() {
		when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(sampleDirectRoom));
		when(riders.findProfilesByIds(anyCollection())).thenReturn(List.of(User.builder().id(user1Id).name("Rider A").build()));
		when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));

		Message sent = chatService.sendMessage(user1Id, Message.builder().roomId(roomId).senderName("WayMate AI Assistant")
			.type("AI_RESPONSE").content("Hi").build());

		assertEquals("Rider A", sent.getSenderName());
		assertEquals(user1Id, sent.getSenderId());
		assertEquals("TEXT", sent.getType());
	}
}
