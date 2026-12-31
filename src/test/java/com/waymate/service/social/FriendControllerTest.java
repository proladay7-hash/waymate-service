package com.waymate.service.social;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.identity.CurrentUserService;
import com.waymate.service.identity.TestLogin;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.identity.UserResponse;
import java.util.List;
import java.util.Map;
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
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FriendControllerTest {

	@Mock
	private FriendshipService friendshipService;

	@Mock
	private RiderDirectory riders;

	@Spy
	private CurrentUserService currentUser = new CurrentUserService(null);

	@InjectMocks
	private FriendController friendController;

	private UUID userId;
	private UUID friendId;
	private UUID friendshipId;

	@BeforeEach
	void setUp() {
		userId = UUID.randomUUID();
		TestLogin.as(userId);
		friendId = UUID.randomUUID();
		friendshipId = UUID.randomUUID();
	}

	@Test
	@DisplayName("getFriends returns list of accepted user responses")
	void getFriends_ReturnsOk() {
		User friend = User.builder().id(friendId).name("Rider B").build();
		when(friendshipService.getFriends(userId)).thenReturn(List.of(friend));

		ResponseEntity<List<UserResponse>> response = friendController.getFriends(userId);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals(1, response.getBody().size());
		assertEquals("Rider B", response.getBody().get(0).getName());
	}

	@Test
	@DisplayName("sendFriendRequest returns updated friendship")
	void sendFriendRequest_ReturnsOk() {
		FriendController.SendFriendRequestPayload payload = FriendController.SendFriendRequestPayload.builder()
			.senderId(userId)
			.targetUserId(friendId)
			.build();
		Friendship f = Friendship.builder().id(friendshipId).status("PENDING").build();
		when(friendshipService.sendFriendRequest(userId, friendId)).thenReturn(f);

		ResponseEntity<Friendship> response = friendController.sendFriendRequest(payload);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals("PENDING", response.getBody().getStatus());
	}

	@Test
	@DisplayName("acceptFriendRequest returns accepted friendship")
	void acceptFriendRequest_ReturnsOk() {
		FriendController.AcceptFriendRequestPayload payload = FriendController.AcceptFriendRequestPayload.builder()
			.friendshipId(friendshipId)
			.currentUserId(userId)
			.build();
		Friendship f = Friendship.builder().id(friendshipId).status("ACCEPTED").build();
		when(friendshipService.acceptFriendRequest(friendshipId, userId)).thenReturn(f);

		ResponseEntity<Friendship> response = friendController.acceptFriendRequest(payload);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals("ACCEPTED", response.getBody().getStatus());
	}

	@Test
	@DisplayName("getStatus returns current connection state")
	void getStatus_ReturnsOk() {
		when(friendshipService.getStatus(userId, friendId)).thenReturn("FRIENDS");

		ResponseEntity<Map<String, String>> response = friendController.getStatus(userId, friendId);

		assertNotNull(response);
		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals("FRIENDS", response.getBody().get("status"));
	}

	@Test
	@DisplayName("search results contain no contact data or position")
	void searchUsers_HidesPrivateData() {
		User other = User.builder().id(friendId).name("Rider B").email("b@waymate.com").phoneNumber("0900").latitude(10.0).longitude(106.0).build();
		when(riders.searchUsers("rider")).thenReturn(List.of(other));

		UserResponse found = friendController.searchUsers(" rider ").getBody().get(0);

		assertEquals("Rider B", found.getName());
		assertNull(found.getEmail());
		assertNull(found.getPhoneNumber());
		assertNull(found.getLatitude());
		assertNull(found.getLongitude());
	}

	@Test
	@DisplayName("friends and requests of another rider are forbidden")
	void otherRider_IsForbidden() {
		assertThrows(ForbiddenException.class, () -> friendController.getFriends(friendId));
		assertThrows(ForbiddenException.class, () -> friendController.getPendingRequests(friendId));
		assertThrows(ForbiddenException.class, () -> friendController.sendFriendRequest(new FriendController.SendFriendRequestPayload(friendId, userId)));
	}
}
