package com.waymate.service.social;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.PairLock;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.notification.NotificationRequested;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service managing friend requests, connections, and social rider networks.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FriendshipService {

	private final FriendshipRepository friendshipRepository;
	private final RiderDirectory riders;
	private final PairLock pairLock;
	private final ApplicationEventPublisher events;

	/**
	 * Send a friend request to another rider. When both ask at the same moment, the second request waits for the
	 * first, finds it and accepts it.
	 */
	@Transactional
	public Friendship sendFriendRequest(UUID senderId, UUID targetUserId) {
		if (senderId == null || targetUserId == null) {
			throw new IllegalArgumentException("senderId and targetUserId are required");
		}
		if (senderId.equals(targetUserId)) {
			throw new IllegalArgumentException("Cannot send friend request to yourself");
		}

		pairLock.acquire("friendship", senderId, targetUserId);
		Optional<Friendship> existing = friendshipRepository.findRelationshipBetween(senderId, targetUserId);
		if (existing.isPresent()) {
			Friendship f = existing.get();
			if ("ACCEPTED".equalsIgnoreCase(f.getStatus())) {
				return f; // Already friends
			}
			if (senderId.equals(f.getActionUserId())) {
				return f; // Already asked: do not notify the other rider again
			}
			return acceptFriendRequest(f.getId(), senderId); // Both asked each other
		}

		Friendship friendship = Friendship.builder()
			.user1Id(senderId)
			.user2Id(targetUserId)
			.status("PENDING")
			.actionUserId(senderId)
			.build();

		Friendship saved = friendshipRepository.save(friendship);
		log.info("User {} sent a friend request to {}", senderId, targetUserId);
		notifyFriendEvent(saved, targetUserId, senderId, "FRIEND_REQUEST", " sent you a friend request 🤝");
		return saved;
	}

	private void notifyFriendEvent(Friendship friendship, UUID recipientId, UUID actorId, String type, String action) {
		User actor = profiles(List.of(actorId)).get(actorId);
		String name = actor != null && actor.getName() != null ? actor.getName() : "A rider";
		events.publishEvent(NotificationRequested.forRider(recipientId, name + action,
			"FRIEND_REQUEST".equals(type) ? "Open your notifications in WayMate to answer." : "You can now chat and ride together.", type,
			actorId, name, actor != null ? actor.getAvatar() : null,
			friendship.getId() != null ? friendship.getId().toString() : null));
	}

	private Map<UUID, User> profiles(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		Map<UUID, User> byId = new HashMap<>();
		riders.findProfilesByIds(ids).forEach(user -> byId.put(user.getId(), user));
		return byId;
	}

	/** Ids of all accepted friends. */
	public List<UUID> getFriendIds(UUID userId) {
		if (userId == null) {
			return List.of();
		}
		return friendshipRepository.findAcceptedFriends(userId).stream()
			.map(f -> userId.equals(f.getUser1Id()) ? f.getUser2Id() : f.getUser1Id())
			.filter(Objects::nonNull)
			.distinct()
			.toList();
	}

	/**
	 * Accept a friend request.
	 */
	@Transactional
	public Friendship acceptFriendRequest(UUID friendshipId, UUID currentUserId) {
		Friendship f = friendshipRepository.findById(friendshipId)
			.orElseThrow(() -> new IllegalArgumentException("Friend request not found"));

		if ("ACCEPTED".equalsIgnoreCase(f.getStatus())) {
			return f;
		}
		UUID requesterId = f.getActionUserId();
		boolean involved = currentUserId != null && (currentUserId.equals(f.getUser1Id()) || currentUserId.equals(f.getUser2Id()));
		if (!involved || currentUserId.equals(requesterId)) {
			throw new ForbiddenException("Only the rider who received the request can accept it");
		}
		f.setStatus("ACCEPTED");
		f.setActionUserId(currentUserId);
		Friendship saved = friendshipRepository.save(f);
		if (requesterId != null && currentUserId != null && !requesterId.equals(currentUserId)) {
			notifyFriendEvent(saved, requesterId, currentUserId, "FRIEND_ACCEPTED", " accepted your friend request 🎉");
		}
		return saved;
	}

	/**
	 * Get list of accepted friends for a user.
	 */
	public List<User> getFriends(UUID userId) {
		List<UUID> friendIds = getFriendIds(userId);
		Map<UUID, User> profiles = profiles(friendIds);
		return friendIds.stream().map(profiles::get).filter(Objects::nonNull).toList();
	}

	/**
	 * Get incoming pending friend requests for a user.
	 */
	public List<Map<String, Object>> getPendingRequests(UUID userId) {
		List<Friendship> pendingList = friendshipRepository.findPendingIncomingRequests(userId);
		List<Map<String, Object>> results = new ArrayList<>();
		Map<UUID, User> requesters = profiles(pendingList.stream().map(Friendship::getActionUserId).filter(Objects::nonNull).distinct().toList());

		for (Friendship f : pendingList) {
			User user = requesters.get(f.getActionUserId());
			if (user != null) {
				Map<String, Object> item = new HashMap<>();
				item.put("friendshipId", f.getId());
				item.put("requesterId", user.getId());
				item.put("requesterName", user.getName());
				item.put("requesterAvatar", user.getAvatar());
				item.put("requesterBio", user.getBio());
				item.put("requestedAt", f.getCreatedAt());
				results.add(item);
			}
		}
		return results;
	}

	/**
	 * Check friendship status between two users.
	 * Returns: "FRIENDS", "PENDING_OUTGOING", "PENDING_INCOMING", or "NONE".
	 */
	public String getStatus(UUID currentUserId, UUID targetUserId) {
		if (currentUserId.equals(targetUserId)) {
			return "SELF";
		}
		Optional<Friendship> opt = friendshipRepository.findRelationshipBetween(currentUserId, targetUserId);
		if (opt.isEmpty()) {
			return "NONE";
		}
		Friendship f = opt.get();
		if ("ACCEPTED".equalsIgnoreCase(f.getStatus())) {
			return "FRIENDS";
		}
		if ("PENDING".equalsIgnoreCase(f.getStatus())) {
			return currentUserId.equals(f.getActionUserId()) ? "PENDING_OUTGOING" : "PENDING_INCOMING";
		}
		return "NONE";
	}
}
