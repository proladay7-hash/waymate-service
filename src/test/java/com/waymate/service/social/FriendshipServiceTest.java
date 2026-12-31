package com.waymate.service.social;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.PairLock;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.notification.NotificationRequested;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
class FriendshipServiceTest {

	@Mock
	private FriendshipRepository friendshipRepository;

	@Mock
	private RiderDirectory riders;

	@Mock
	private PairLock pairLock;

	@Mock
	private ApplicationEventPublisher events;

	@InjectMocks
	private FriendshipService friendshipService;

	private UUID user1Id;
	private UUID user2Id;
	private UUID friendshipId;
	private Friendship friendship;
	private User user2;

	@BeforeEach
	void setUp() {
		user1Id = UUID.randomUUID();
		user2Id = UUID.randomUUID();
		friendshipId = UUID.randomUUID();

		friendship = Friendship.builder()
			.id(friendshipId)
			.user1Id(user1Id)
			.user2Id(user2Id)
			.status("PENDING")
			.actionUserId(user1Id)
			.createdAt(Instant.now())
			.build();

		user2 = User.builder()
			.id(user2Id)
			.name("Rider B")
			.avatar("avatar2.jpg")
			.build();
	}

	@Test
	@DisplayName("sendFriendRequest throws when sending to self")
	void sendFriendRequest_Self_ThrowsException() {
		assertThrows(IllegalArgumentException.class, () -> friendshipService.sendFriendRequest(user1Id, user1Id));
	}

	@Test
	@DisplayName("sendFriendRequest creates new pending request when no relation exists")
	void sendFriendRequest_NewRequest() {
		when(friendshipRepository.findRelationshipBetween(user1Id, user2Id)).thenReturn(Optional.empty());
		when(friendshipRepository.save(any(Friendship.class))).thenAnswer(inv -> inv.getArgument(0));

		Friendship created = friendshipService.sendFriendRequest(user1Id, user2Id);

		assertNotNull(created);
		assertEquals("PENDING", created.getStatus());
		assertEquals(user1Id, created.getActionUserId());
		verify(friendshipRepository).save(any(Friendship.class));
		verifyNotified(user2Id, "FRIEND_REQUEST", user1Id);
	}

	@Test
	@DisplayName("sendFriendRequest returns existing when already friends")
	void sendFriendRequest_AlreadyFriends() {
		friendship.setStatus("ACCEPTED");
		when(friendshipRepository.findRelationshipBetween(user1Id, user2Id)).thenReturn(Optional.of(friendship));

		Friendship res = friendshipService.sendFriendRequest(user1Id, user2Id);

		assertEquals("ACCEPTED", res.getStatus());
		verify(friendshipRepository, never()).save(any());
	}

	@Test
	@DisplayName("acceptFriendRequest updates status to ACCEPTED")
	void acceptFriendRequest_Success() {
		when(friendshipRepository.findById(friendshipId)).thenReturn(Optional.of(friendship));
		when(friendshipRepository.save(any(Friendship.class))).thenAnswer(inv -> inv.getArgument(0));

		Friendship accepted = friendshipService.acceptFriendRequest(friendshipId, user2Id);

		assertEquals("ACCEPTED", accepted.getStatus());
		assertEquals(user2Id, accepted.getActionUserId());
		verifyNotified(user1Id, "FRIEND_ACCEPTED", user2Id);
	}

	@Test
	@DisplayName("neither the sender nor a third rider can accept a request")
	void acceptFriendRequest_NotRecipient() {
		when(friendshipRepository.findById(friendshipId)).thenReturn(Optional.of(friendship));

		assertThrows(ForbiddenException.class, () -> friendshipService.acceptFriendRequest(friendshipId, user1Id));
		assertThrows(ForbiddenException.class, () -> friendshipService.acceptFriendRequest(friendshipId, UUID.randomUUID()));
	}

	@Test
	@DisplayName("getFriends returns list of accepted friends")
	void getFriends_Success() {
		friendship.setStatus("ACCEPTED");
		when(friendshipRepository.findAcceptedFriends(user1Id)).thenReturn(List.of(friendship));
		when(riders.findProfilesByIds(anyCollection())).thenReturn(List.of(user2));

		List<User> friends = friendshipService.getFriends(user1Id);

		assertNotNull(friends);
		assertEquals(1, friends.size());
		assertEquals("Rider B", friends.get(0).getName());
	}

	@Test
	@DisplayName("getPendingRequests returns incoming requests with requester profile")
	void getPendingRequests_Success() {
		when(friendshipRepository.findPendingIncomingRequests(user2Id)).thenReturn(List.of(friendship));
		when(riders.findProfilesByIds(anyCollection())).thenReturn(List.of(User.builder().id(user1Id).name("Rider A").build()));

		List<Map<String, Object>> pending = friendshipService.getPendingRequests(user2Id);

		assertNotNull(pending);
		assertEquals(1, pending.size());
		assertEquals("Rider A", pending.get(0).get("requesterName"));
	}

	@Test
	@DisplayName("getStatus correctly identifies FRIENDS, PENDING, and NONE")
	void getStatus_VariousCases() {
		assertEquals("SELF", friendshipService.getStatus(user1Id, user1Id));

		when(friendshipRepository.findRelationshipBetween(user1Id, user2Id)).thenReturn(Optional.empty());
		assertEquals("NONE", friendshipService.getStatus(user1Id, user2Id));

		when(friendshipRepository.findRelationshipBetween(user1Id, user2Id)).thenReturn(Optional.of(friendship));
		assertEquals("PENDING_OUTGOING", friendshipService.getStatus(user1Id, user2Id));
		when(friendshipRepository.findRelationshipBetween(user2Id, user1Id)).thenReturn(Optional.of(friendship));
		assertEquals("PENDING_INCOMING", friendshipService.getStatus(user2Id, user1Id));

		friendship.setStatus("ACCEPTED");
		assertEquals("FRIENDS", friendshipService.getStatus(user1Id, user2Id));
	}

	private void verifyNotified(UUID recipient, String type, UUID sender) {
		verify(events).publishEvent(argThat((Object event) -> event instanceof NotificationRequested n
			&& n.recipients().getFirst().userId().equals(recipient) && n.type().equals(type) && n.senderId().equals(sender)));
	}
}
