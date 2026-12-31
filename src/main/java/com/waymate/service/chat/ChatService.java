package com.waymate.service.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.chat.MessageRepository.RoomUnread;
import com.waymate.service.common.AfterCommit;
import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.PairLock;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service managing chat rooms, messages, group conversations, and delivery statuses.
 *
 * <p>PostgreSQL is the source of truth. Redis only holds two caches, each safe to lose at any time: the recent
 * messages of a room and the member ids of a room (needed on every typing event). Both change only after the commit.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChatService {

	/** Number of most recent messages returned by the history endpoint, from cache or database alike. */
	static final int HISTORY_LIMIT = 200;
	private static final Duration HISTORY_TTL = Duration.ofDays(7);
	private static final Duration MEMBERS_TTL = Duration.ofMinutes(10);
	private static final String DEFAULT_GROUP_AVATAR = "https://images.unsplash.com/photo-1558981403-c5f9899a28bc?auto=format&fit=crop&w=300&q=80";

	private final ChatRoomRepository chatRoomRepository;
	private final MessageRepository messageRepository;
	private final RiderDirectory riders;
	private final PairLock pairLock;
	private final StringRedisTemplate redisTemplate;
	private final ObjectMapper objectMapper;

	/**
	 * Get all chat rooms (direct & group) that a user is a member of.
	 */
	public List<ChatRoom> getUserRooms(UUID userId) {
		requireId(userId, "userId");
		List<ChatRoom> rooms = chatRoomRepository.findRoomsByUserId(userId);

		// Load every conversation partner with one query instead of one query per room.
		Set<UUID> partnerIds = rooms.stream()
			.filter(ChatService::isDirect)
			.map(room -> partnerOf(room, userId))
			.filter(Objects::nonNull)
			.collect(Collectors.toSet());
		Map<UUID, User> partners = loadProfiles(partnerIds);
		Map<UUID, Long> unread = unreadPerRoom(userId);

		for (ChatRoom room : rooms) {
			if (isDirect(room)) {
				applyPartner(room, partners.get(partnerOf(room, userId)));
			}
			room.setUnreadCount(unread.getOrDefault(room.getId(), 0L).intValue());
		}
		return rooms;
	}

	/**
	 * Get total unread messages count for a user across all joined conversations.
	 */
	public long getTotalUnreadCount(UUID userId) {
		requireId(userId, "userId");
		return unreadPerRoom(userId).values().stream().mapToLong(Long::longValue).sum();
	}

	/** Rooms without unread messages are not in the map. */
	private Map<UUID, Long> unreadPerRoom(UUID userId) {
		try {
			return messageRepository.countUnreadPerRoom(userId).stream().collect(Collectors.toMap(RoomUnread::getRoomId, RoomUnread::getUnread));
		} catch (Exception e) {
			log.warn("Could not count unread messages of user {}: {}", userId, e.getMessage());
			return Map.of();
		}
	}

	/**
	 * Get or create a 1-on-1 direct chat room between two users. When both open it for the first time at the same
	 * moment, one waits for the other and gets the same room.
	 */
	@Transactional
	public ChatRoom getOrCreateDirectRoom(UUID user1Id, UUID user2Id) {
		requireId(user1Id, "currentUserId");
		requireId(user2Id, "otherUserId");
		User partner = loadProfiles(List.of(user2Id)).get(user2Id);

		String key = PairLock.key(user1Id, user2Id);
		pairLock.acquire("chat", user1Id, user2Id);
		ChatRoom room = chatRoomRepository.findByDirectKey(key).orElseGet(() -> {
			ChatRoom created = chatRoomRepository.save(ChatRoom.builder()
				.name(partner != null ? partner.getName() : "Rider")
				.type("DIRECT")
				.avatar(partner != null ? partner.getAvatar() : null)
				.createdById(user1Id)
				.directKey(key)
				.memberIds(new HashSet<>(List.of(user1Id, user2Id)))
				.build());
			log.info("Created direct room {}", created.getId());
			return created;
		});
		// Each of the two sees the name of the other, so it is shown on a copy and not stored.
		ChatRoom view = room.toBuilder().build();
		applyPartner(view, partner);
		return view;
	}

	/**
	 * Create a new multi-member group chat room.
	 */
	public ChatRoom createGroupRoom(UUID creatorId, String groupName, String avatar, List<UUID> memberIds) {
		requireId(creatorId, "creatorId");
		Set<UUID> members = new HashSet<>();
		members.add(creatorId);
		addIds(members, memberIds);

		ChatRoom saved = chatRoomRepository.save(ChatRoom.builder()
			.name(isBlank(groupName) ? "Riders Adventure Group" : groupName.trim())
			.type("GROUP")
			.avatar(isBlank(avatar) ? DEFAULT_GROUP_AVATAR : avatar)
			.createdById(creatorId)
			.memberIds(members)
			.build());
		log.info("Created group room {} with {} members", saved.getId(), members.size());
		return saved;
	}

	/**
	 * Add member(s) to an existing group room.
	 */
	@Transactional
	public ChatRoom addMembersToGroup(UUID roomId, List<UUID> newMemberIds, UUID addedBy) {
		requireId(roomId, "roomId");
		ChatRoom room = chatRoomRepository.findByIdForUpdate(roomId)
			.orElseThrow(() -> new IllegalArgumentException("Chat room not found with id: " + roomId));
		requireMember(roomId, addedBy);
		if (isDirect(room)) {
			throw new IllegalArgumentException("Members can only be added to a group chat");
		}

		addIds(room.getMemberIds(), newMemberIds);

		ChatRoom saved = chatRoomRepository.save(room);
		AfterCommit.run(() -> evict(membersKey(roomId)));
		log.info("Room {} now has {} members", roomId, saved.getMemberIds().size());
		return saved;
	}

	/**
	 * Get the most recent messages of a room, oldest first. Served from Redis when possible.
	 */
	public List<Message> getRoomMessages(UUID roomId, UUID readerId) {
		requireId(roomId, "roomId");
		requireMember(roomId, readerId);
		String cacheKey = historyKey(roomId);
		try {
			List<String> cached = redisTemplate.opsForList().range(cacheKey, 0, -1);
			if (cached != null && !cached.isEmpty()) {
				List<Message> messages = new ArrayList<>(cached.size());
				for (String json : cached) {
					messages.add(objectMapper.readValue(json, Message.class));
				}
				return messages;
			}
		} catch (Exception e) {
			log.warn("Chat history cache read failed for room {}: {}", roomId, e.getMessage());
		}

		List<Message> recent = messageRepository.findRecentMessagesByRoomId(roomId, HISTORY_LIMIT);
		if (recent == null || recent.isEmpty()) {
			return Collections.emptyList();
		}
		List<Message> messages = new ArrayList<>(recent);
		Collections.reverse(messages);
		cacheHistory(cacheKey, messages);
		return messages;
	}

	/** @throws ForbiddenException when the rider is not in the room, or the room does not exist */
	public void requireMember(UUID roomId, UUID userId) {
		if (userId == null || !getRoomMemberIds(roomId).contains(userId.toString())) {
			throw new ForbiddenException("You are not a member of this chat.");
		}
	}

	/**
	 * Store a message written by a rider. Room membership is checked, and name and avatar come from the
	 * rider's account so that nobody can write under another name.
	 */
	@Transactional
	public Message sendMessage(UUID senderId, Message draft) {
		requireMember(draft.getRoomId(), senderId);
		User sender = loadProfiles(List.of(senderId)).get(senderId);
		draft.setSenderId(senderId);
		draft.setSenderName(sender != null && sender.getName() != null ? sender.getName() : "Rider");
		draft.setSenderAvatar(sender != null ? sender.getAvatar() : null);
		draft.setStatus("SENT");
		draft.setCreatedAt(Instant.now());
		// Reserved for the assistant's answers.
		draft.setType(isBlank(draft.getType()) || "AI_RESPONSE".equalsIgnoreCase(draft.getType()) ? "TEXT" : draft.getType());
		return saveMessage(draft);
	}

	/**
	 * Get list of member user IDs for a room.
	 */
	public List<String> getRoomMemberIds(UUID roomId) {
		requireId(roomId, "roomId");
		String cacheKey = membersKey(roomId);
		try {
			String cached = redisTemplate.opsForValue().get(cacheKey);
			if (cached != null && !cached.isBlank()) {
				return List.of(cached.split(","));
			}
		} catch (Exception e) {
			log.debug("Room member cache unavailable: {}", e.getMessage());
		}

		List<String> members = chatRoomRepository.findById(roomId)
			.map(room -> room.getMemberIds().stream().map(UUID::toString).toList())
			.orElse(List.of());
		if (!members.isEmpty()) {
			try {
				redisTemplate.opsForValue().set(cacheKey, String.join(",", members), MEMBERS_TTL);
			} catch (Exception e) {
				log.debug("Could not cache members of room {}: {}", roomId, e.getMessage());
			}
		}
		return members;
	}

	/**
	 * Store a new message together with the room preview, then append it to the cached history.
	 */
	@Transactional
	public Message saveMessage(Message message) {
		if (message == null || message.getRoomId() == null) {
			throw new IllegalArgumentException("A message with a roomId is required");
		}
		if (message.getCreatedAt() == null) {
			message.setCreatedAt(Instant.now());
		}
		if (message.getStatus() == null) {
			message.setStatus("SENT");
		}
		if (message.getSenderId() != null) {
			message.getReadByUserIds().add(message.getSenderId());
		}

		Message saved = messageRepository.save(message);
		chatRoomRepository.updateLastMessage(saved.getRoomId(), previewOf(saved), saved.getSenderName(), saved.getCreatedAt());
		AfterCommit.run(() -> appendToHistory(saved));
		log.debug("Saved message {} in room {}", saved.getId(), saved.getRoomId());
		return saved;
	}

	private void appendToHistory(Message message) {
		String cacheKey = historyKey(message.getRoomId());
		try {
			// Only append to a history that is already cached. Creating the list here would make this single
			// message look like the whole conversation on the next read.
			Long length = redisTemplate.opsForList().rightPushIfPresent(cacheKey, objectMapper.writeValueAsString(message));
			if (length != null && length > HISTORY_LIMIT) {
				redisTemplate.opsForList().trim(cacheKey, -HISTORY_LIMIT, -1);
			}
		} catch (Exception e) {
			log.warn("Could not append to cached history of room {}: {}", message.getRoomId(), e.getMessage());
			evict(cacheKey);
		}
	}

	/**
	 * Update message status (DELIVERED or READ).
	 */
	@Transactional
	public Message updateMessageStatus(UUID messageId, String status, UUID userId) {
		requireId(messageId, "messageId");
		if (!"DELIVERED".equalsIgnoreCase(status) && !"READ".equalsIgnoreCase(status)) {
			throw new IllegalArgumentException("Message status must be DELIVERED or READ");
		}
		Message msg = messageRepository.findByIdForUpdate(messageId)
			.orElseThrow(() -> new IllegalArgumentException("Message not found with id: " + messageId));
		requireMember(msg.getRoomId(), userId);

		// A late DELIVERED receipt must not turn a message that was already read back into "delivered".
		if (!"READ".equalsIgnoreCase(msg.getStatus())) {
			msg.setStatus(status.toUpperCase());
		}
		if ("READ".equalsIgnoreCase(status)) {
			msg.getReadByUserIds().add(userId);
		}
		Message saved = messageRepository.save(msg);
		AfterCommit.run(() -> evict(historyKey(saved.getRoomId())));
		return saved;
	}

	/**
	 * Get room by ID.
	 */
	public Optional<ChatRoom> getRoomById(UUID roomId) {
		return roomId == null ? Optional.empty() : chatRoomRepository.findById(roomId);
	}

	/** One-line text shown in the room list and in push notifications. */
	public static String previewOf(Message message) {
		String type = message.getType() != null ? message.getType().toUpperCase() : "TEXT";
		return switch (type) {
			case "IMAGE" -> "📷 [Photo]";
			case "VIDEO" -> "🎥 [Video]";
			case "LOCATION" -> "📍 [Location]";
			case "TRIP" -> "🏍️ [Trip Card]";
			case "AI_RESPONSE" -> "🤖 [WayMate AI Assistant]";
			default -> message.getContent() != null ? message.getContent() : "";
		};
	}

	private void cacheHistory(String cacheKey, List<Message> messages) {
		try {
			List<String> json = new ArrayList<>(messages.size());
			for (Message message : messages) {
				json.add(objectMapper.writeValueAsString(message));
			}
			redisTemplate.delete(cacheKey);
			redisTemplate.opsForList().rightPushAll(cacheKey, json);
			redisTemplate.expire(cacheKey, HISTORY_TTL);
		} catch (Exception e) {
			log.warn("Could not cache chat history {}: {}", cacheKey, e.getMessage());
			evict(cacheKey);
		}
	}

	private Map<UUID, User> loadProfiles(Collection<UUID> userIds) {
		if (userIds.isEmpty()) {
			return Map.of();
		}
		try {
			return riders.findProfilesByIds(userIds).stream()
				.collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
		} catch (Exception e) {
			log.warn("Could not load {} chat profiles: {}", userIds.size(), e.getMessage());
			return Map.of();
		}
	}

	private void applyPartner(ChatRoom room, User partner) {
		if (partner == null) {
			return;
		}
		room.setName(partner.getName());
		if (!isBlank(partner.getAvatar())) {
			room.setAvatar(partner.getAvatar());
		}
	}

	private static UUID partnerOf(ChatRoom room, UUID viewerId) {
		return room.getMemberIds().stream()
			.filter(id -> !id.equals(viewerId))
			.findFirst()
			.orElse(null);
	}

	private void evict(String key) {
		try {
			redisTemplate.delete(key);
		} catch (Exception e) {
			log.warn("Could not evict {}: {}", key, e.getMessage());
		}
	}

	private static void addIds(Set<UUID> members, List<UUID> added) {
		if (added != null) {
			added.stream().filter(Objects::nonNull).forEach(members::add);
		}
	}

	private static boolean isDirect(ChatRoom room) {
		return "DIRECT".equalsIgnoreCase(room.getType());
	}

	private static boolean isBlank(String text) {
		return text == null || text.isBlank();
	}

	private static void requireId(UUID id, String name) {
		if (id == null) {
			throw new IllegalArgumentException(name + " is required");
		}
	}

	private static String historyKey(UUID roomId) {
		return "chat:room:" + roomId + ":history:v2";
	}

	private static String membersKey(UUID roomId) {
		return "chat:room:" + roomId + ":members";
	}
}
