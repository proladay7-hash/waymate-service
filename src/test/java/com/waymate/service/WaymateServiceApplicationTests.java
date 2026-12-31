package com.waymate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.waymate.service.chat.ChatPushService;
import com.waymate.service.chat.ChatRoom;
import com.waymate.service.chat.ChatRoomRepository;
import com.waymate.service.chat.ChatService;
import com.waymate.service.chat.Message;
import com.waymate.service.common.AfterCommit;
import com.waymate.service.garage.CreateMaintenanceHistoryRequest;
import com.waymate.service.garage.CreateMaintenanceRequest;
import com.waymate.service.garage.CreateVehicleRequest;
import com.waymate.service.garage.CustomGarageService;
import com.waymate.service.garage.MaintenanceHistoryResponse;
import com.waymate.service.garage.MaintenanceResponse;
import com.waymate.service.garage.MaintenanceService;
import com.waymate.service.garage.UpdateMaintenanceHistoryRequest;
import com.waymate.service.garage.VehicleCustomDraft;
import com.waymate.service.garage.VehicleService;
import com.waymate.service.identity.SignupRequest;
import com.waymate.service.identity.User;
import com.waymate.service.identity.UserRepository;
import com.waymate.service.identity.UserService;
import com.waymate.service.map.SharedRoute;
import com.waymate.service.map.SharedRouteRepository;
import com.waymate.service.map.SharedRouteService;
import com.waymate.service.media.MediaFile;
import com.waymate.service.media.MediaFileRepository;
import com.waymate.service.notification.NotificationRequested;
import com.waymate.service.notification.Topics;
import com.waymate.service.premium.PremiumMembershipRepository;
import com.waymate.service.premium.PremiumService;
import com.waymate.service.premium.SubscriptionOrder;
import com.waymate.service.premium.SubscriptionOrderRepository;
import com.waymate.service.social.Friendship;
import com.waymate.service.social.FriendshipRepository;
import com.waymate.service.social.FriendshipService;
import com.waymate.service.social.Post;
import com.waymate.service.social.PostComment;
import com.waymate.service.social.PostCommentRepository;
import com.waymate.service.social.PostCounterStore;
import com.waymate.service.social.PostRepository;
import com.waymate.service.social.PostService;
import com.waymate.service.social.Trip;
import com.waymate.service.social.TripService;
import com.waymate.service.sos.SosAlertService;
import com.waymate.service.sos.SosRepository;
import com.waymate.service.sos.SosRequest;
import com.waymate.service.sos.SosService;
import com.waymate.service.traffic.RideSession;
import com.waymate.service.traffic.RideSessionRepository;
import com.waymate.service.traffic.TrafficReport;
import com.waymate.service.traffic.TrafficReportRepository;
import com.waymate.service.traffic.TrafficReportService;
import com.waymate.service.traffic.VehicleType;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Starts the whole server with a real PostgreSQL, Redis and Kafka, so it only runs where RUN_INTEGRATION_TESTS=true (CI).
 * Hibernate compares every entity with the schema at the start. The tests cover what mocks cannot: queries,
 * constraints, rollbacks and requests that arrive at the same moment.
 */
@SpringBootTest
@Import(KafkaMessages.class)
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class WaymateServiceApplicationTests {

	private static final int PARALLEL = 8;

	@Autowired private JdbcTemplate jdbc;
	@Autowired private TransactionTemplate transaction;
	@Autowired private ApplicationEventPublisher events;
	@Autowired private UserRepository users;
	@Autowired private UserService userService;
	@Autowired private VehicleService vehicles;
	@Autowired private MaintenanceService maintenance;
	@Autowired private CustomGarageService garage;
	@Autowired private FriendshipService friends;
	@Autowired private FriendshipRepository friendships;
	@Autowired private PostService posts;
	@Autowired private PostRepository postRepository;
	@Autowired private PostCommentRepository comments;
	@Autowired private PostCounterStore counters;
	@Autowired private ChatService chat;
	@Autowired private ChatPushService chatPush;
	@Autowired private ChatRoomRepository rooms;
	@Autowired private KafkaMessages kafka;
	@Autowired private SosAlertService sosAlerts;
	@Autowired private MediaFileRepository media;
	@Autowired private SosService sos;
	@Autowired private SosRepository sosRepository;
	@Autowired private TripService trips;
	@Autowired private SharedRouteService routes;
	@Autowired private SharedRouteRepository routeRepository;
	@Autowired private RideSessionRepository rides;
	@Autowired private TrafficReportService reports;
	@Autowired private TrafficReportRepository reportRepository;
	@Autowired private PremiumService premium;
	@Autowired private PremiumMembershipRepository memberships;
	@Autowired private SubscriptionOrderRepository orders;

	private User rider(String name) {
		return users.save(User.builder().name(name).email(UUID.randomUUID() + "@example.com").build());
	}

	private List<UUID> riders(int count) {
		return IntStream.range(0, count).mapToObj(i -> rider("Rider " + i).getId()).toList();
	}

	private int count(String sql, Object... args) {
		return jdbc.queryForObject("select count(*) from " + sql, Integer.class, args);
	}

	/** Starts all tasks at the same moment and returns the failures. */
	private static List<Throwable> atOnce(List<Callable<?>> tasks) throws InterruptedException {
		CountDownLatch start = new CountDownLatch(1);
		List<Throwable> failures = new ArrayList<>();
		try (ExecutorService executor = Executors.newFixedThreadPool(tasks.size())) {
			List<Future<?>> running = new ArrayList<>();
			for (Callable<?> task : tasks) {
				running.add(executor.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			start.countDown();
			for (Future<?> future : running) {
				try {
					future.get();
				} catch (ExecutionException e) {
					failures.add(e.getCause());
				}
			}
		}
		return failures;
	}

	/** How many notifications for the rider were handed over to notification-service. */
	private long requested(UUID rider) {
		return kafka.notificationsFor(rider, Topics.NOTIFICATION_REQUESTED);
	}

	private static void eventually(BooleanSupplier condition) throws InterruptedException {
		for (int i = 0; i < 300 && !condition.getAsBoolean(); i++) {
			Thread.sleep(50);
		}
		assertTrue(condition.getAsBoolean());
	}

	@Test
	@DisplayName("a new database has the schema, the suggested trips and the parts of the garage")
	void startsWithData() {
		assertTrue(trips.getAllTrips().stream().map(Trip::getId).toList().containsAll(List.of("trip-1", "trip-2", "trip-3")));
		assertEquals(155, garage.getShopGears(null, null, null).size());
	}

	@Test
	@DisplayName("one address becomes one account, however often sign-up is pressed")
	void signupOnce() throws Exception {
		String email = UUID.randomUUID() + "@Example.com";
		List<Throwable> failures = atOnce(Collections.nCopies(PARALLEL, () -> userService.signup(
			SignupRequest.builder().name("Lan").email(email).password("secret1").build())));

		assertEquals(PARALLEL - 1, failures.size());
		failures.forEach(e -> assertEquals("An account with this email already exists", e.getMessage()));
		assertEquals(1, count("users where email = ?", email.toLowerCase()));
	}

	@Test
	@DisplayName("saving an account does not write back an old position")
	void updatesOnlyChangedColumns() {
		UUID id = rider("Lan").getId();
		transaction.executeWithoutResult(status -> {
			User loaded = users.findById(id).orElseThrow();
			jdbc.update("update users set bio = 'changed meanwhile' where id = ?", id);
			loaded.setName("Lan Anh");
		});
		userService.updateLocation(id, 11.9, 108.4);
		userService.updateAvatar(id, "new.jpg");

		User stored = users.findById(id).orElseThrow();
		assertEquals("changed meanwhile", stored.getBio());
		assertEquals("Lan Anh", stored.getName());
		assertEquals(11.9, stored.getLatitude());
		assertEquals("new.jpg", stored.getAvatar());
	}

	@Test
	@DisplayName("riders are found by part of the name or the whole address, and special characters are only text")
	void searchUsers() {
		String unique = "Rider_" + UUID.randomUUID();
		User user = rider(unique);
		assertEquals(1, users.searchUsers(unique.substring(3).toUpperCase()).size());
		assertEquals(1, users.searchUsers(user.getEmail().toUpperCase()).size());
		assertEquals(0, users.searchUsers(user.getEmail().substring(2)).size());
		assertEquals(0, users.searchUsers("%" + unique).size());
	}

	@Test
	@DisplayName("a maintenance record and its items are stored, changed and deleted together")
	void maintenanceRecord() {
		UUID owner = rider("Lan").getId();
		UUID vehicle = vehicles.createVehicle(owner, CreateVehicleRequest.builder().name("MT-03").brand("Yamaha").build()).getId();
		MaintenanceHistoryResponse created = maintenance.createMaintenanceHistory(vehicle, CreateMaintenanceHistoryRequest.builder()
			.name("5,000 km").total(300_000.0).location("Shop").maintenanceRequests(List.of(
				CreateMaintenanceRequest.builder().name("Oil").price(200_000.0).build(),
				CreateMaintenanceRequest.builder().name("Chain").price(100_000.0).build())).build(), owner);

		MaintenanceHistoryResponse updated = maintenance.updateMaintenanceHistory(UpdateMaintenanceHistoryRequest.builder()
			.id(created.getId()).maintenanceRequests(List.of(
				CreateMaintenanceRequest.builder().name("oil").price(250_000.0).build(),
				CreateMaintenanceRequest.builder().name("Brakes").price(90_000.0).build())).build(), owner);

		assertEquals(Set.of("oil", "Brakes"), Set.copyOf(updated.getMaintenances().stream().map(MaintenanceResponse::getName).toList()));
		List<MaintenanceHistoryResponse> stored = maintenance.getAllByVehicleId(vehicle, owner);
		assertEquals(1, stored.size());
		assertEquals(vehicle, stored.getFirst().getVehicleId());
		assertEquals(2, stored.getFirst().getMaintenances().size());
		assertTrue(stored.getFirst().getMaintenances().stream().allMatch(item -> item.getId() != null && item.getUpdatedAt() != null));

		vehicles.deleteVehicle(vehicle, owner);
		assertEquals(0, count("maintenances where maintenance_history_id = ?", created.getId()));
	}

	@Test
	@DisplayName("two riders who ask each other at the same moment become friends once")
	void friendsOnce() throws Exception {
		UUID a = rider("A").getId();
		UUID b = rider("B").getId();
		assertEquals(List.of(), atOnce(List.of(() -> friends.sendFriendRequest(a, b), () -> friends.sendFriendRequest(b, a))));

		assertEquals(1, count("friendships where user1_id in (?, ?)", a, b));
		assertEquals("FRIENDS", friends.getStatus(a, b));
		assertEquals(List.of(b), friends.getFriendIds(a));
		assertThrows(DataIntegrityViolationException.class,
			() -> friendships.save(Friendship.builder().user1Id(b).user2Id(a).actionUserId(b).build()));
		eventually(() -> requested(a) + requested(b) == 2);
	}

	@Test
	@DisplayName("likes on a comment at the same moment all count")
	void commentLikes() throws Exception {
		UUID author = rider("Author").getId();
		Post post = postRepository.save(Post.builder().authorId(author).content("Hi").mediaUrls(List.of("a.jpg", "b.jpg")).build());
		PostComment comment = posts.addComment(post.getId(), author, null, null, "Nice");
		PostComment reply = posts.addComment(post.getId(), author, null, null, "Thanks", comment.getId(), null, null, null);
		assertEquals(comment.getId(), reply.getRootCommentId());

		List<Callable<?>> likes = new ArrayList<>();
		riders(PARALLEL).forEach(id -> likes.add(() -> posts.toggleCommentLike(comment.getId(), id)));
		assertEquals(List.of(), atOnce(likes));

		PostComment stored = comments.findCommentsByPostId(post.getId()).getFirst();
		assertEquals(PARALLEL, stored.getLikeCount());
		assertEquals(PARALLEL, stored.getLikedByUserIds().size());
		assertEquals(List.of("a.jpg", "b.jpg"), postRepository.findById(post.getId()).orElseThrow().getMediaUrls());
	}

	@Test
	@DisplayName("without Redis, likes on a post at the same moment all count in the database")
	void postCounters() throws Exception {
		UUID author = rider("Author").getId();
		UUID post = postRepository.save(Post.builder().authorId(author).content("Hi").build()).getId();
		List<UUID> likers = riders(PARALLEL);
		List<Callable<?>> tasks = new ArrayList<>();
		likers.forEach(id -> tasks.add(() -> counters.toggleLike(post, id)));
		tasks.add(() -> counters.increment(post, 1, 0));
		tasks.add(() -> counters.increment(post, 1, 1));
		assertEquals(List.of(), atOnce(tasks));

		Post stored = postRepository.findById(post).orElseThrow();
		assertEquals(PARALLEL, stored.getLikeCount());
		assertEquals(2, stored.getCommentCount());
		assertEquals(1, stored.getShareCount());

		// The live counters replace the stored ones; accounts that no longer exist are left out.
		counters.save(post, 2, 3, 4, Set.of(likers.getFirst(), author, UUID.randomUUID()));
		assertEquals(Set.of(likers.getFirst(), author), postRepository.findById(post).orElseThrow().getLikedByUserIds());
	}

	@Test
	@DisplayName("a direct chat exists once, and messages update preview, receipts and unread counts together")
	void chat() throws Exception {
		User a = rider("An");
		User b = rider("Binh");
		assertEquals(List.of(), atOnce(List.of(() -> chat.getOrCreateDirectRoom(a.getId(), b.getId()),
			() -> chat.getOrCreateDirectRoom(b.getId(), a.getId()))));
		ChatRoom room = chat.getOrCreateDirectRoom(a.getId(), b.getId());
		assertEquals("Binh", room.getName());
		assertEquals("An", chat.getOrCreateDirectRoom(b.getId(), a.getId()).getName());
		assertEquals(1, rooms.findRoomsByUserId(a.getId()).size());

		List<Callable<?>> sending = new ArrayList<>();
		IntStream.range(0, PARALLEL).forEach(i -> sending.add(() -> chat.sendMessage(a.getId(),
			Message.builder().roomId(room.getId()).content("Hi " + i).build())));
		assertEquals(List.of(), atOnce(sending));

		List<Message> history = chat.getRoomMessages(room.getId(), b.getId());
		assertEquals(PARALLEL, history.size());
		// Several messages can have exactly the same time, then each of them is a correct preview.
		Instant newest = history.getLast().getCreatedAt();
		assertTrue(history.stream().filter(message -> message.getCreatedAt().equals(newest)).map(Message::getContent).toList()
			.contains(chat.getUserRooms(b.getId()).getFirst().getLastMessageContent()));
		assertEquals(PARALLEL, chat.getUserRooms(b.getId()).getFirst().getUnreadCount());
		assertEquals(PARALLEL, chat.getTotalUnreadCount(b.getId()));
		assertEquals(0, chat.getTotalUnreadCount(a.getId()));

		UUID first = history.getFirst().getId();
		assertEquals(List.of(), atOnce(List.of(() -> chat.updateMessageStatus(first, "DELIVERED", b.getId()),
			() -> chat.updateMessageStatus(first, "READ", b.getId()))));
		Message read = chat.getRoomMessages(room.getId(), b.getId()).getFirst();
		assertEquals("READ", read.getStatus());
		assertEquals(Set.of(a.getId(), b.getId()), read.getReadByUserIds());
		assertEquals(PARALLEL - 1, chat.getTotalUnreadCount(b.getId()));
	}

	@Test
	@DisplayName("members added to a group at the same moment are all in it")
	void groupMembers() throws Exception {
		UUID owner = rider("Owner").getId();
		UUID group = chat.createGroupRoom(owner, "Trip", null, List.of()).getId();
		List<Callable<?>> adding = new ArrayList<>();
		riders(PARALLEL).forEach(id -> adding.add(() -> chat.addMembersToGroup(group, List.of(id), owner)));
		assertEquals(List.of(), atOnce(adding));
		assertEquals(PARALLEL + 1, chat.getRoomMemberIds(group).size());
	}

	@Test
	@DisplayName("what follows from a change happens after the commit, and not at all after a rollback")
	void afterCommitOnly() throws Exception {
		UUID kept = rider("Kept").getId();
		UUID lost = rider("Lost").getId();
		List<String> done = new ArrayList<>();
		assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
			events.publishEvent(NotificationRequested.forRider(lost, "T", "C", "TEST", null, "WayMate", null, null));
			AfterCommit.run(() -> done.add("rolled back"));
			throw new IllegalStateException("undo");
		}));
		transaction.executeWithoutResult(status -> {
			events.publishEvent(NotificationRequested.forRider(kept, "T", "C", "TEST", null, "WayMate", null, null));
			AfterCommit.run(() -> done.add("committed"));
			assertEquals(List.of(), done);
		});

		assertEquals(List.of("committed"), done);
		eventually(() -> requested(kept) == 1);
		assertEquals(0, requested(lost));
		// Removed from the outbox once Kafka has it
		eventually(() -> count("outbox where event_key = ?", kept.toString()) == 0);
	}

	@Test
	@DisplayName("an SOS names the first vehicle and alerts riders nearby")
	void sosAlert() throws Exception {
		User sender = rider("Lan");
		vehicles.createVehicle(sender.getId(), CreateVehicleRequest.builder().name("MT-03").brand("Yamaha").build());
		User near = rider("Near");
		userService.updateLocation(near.getId(), 20.001, 105.001);
		User far = rider("Far");
		userService.updateLocation(far.getId(), 12.0, 108.0);

		UUID id = sos.createSos(SosRequest.builder().userId(sender.getId()).name("Flat tyre").latitude(20.0).longitude(105.0).build()).getId();

		assertEquals("Yamaha MT-03 (No Plate)", sos.getSosById(id).getBikeInfo());
		assertEquals("Lan", sos.getSosById(id).getUserName());
		assertTrue(sosRepository.findAllActiveSos().stream().anyMatch(s -> s.getId().equals(id) && "Lan".equals(s.getUser().getName())));
		eventually(() -> kafka.notificationsFor(near.getId(), Topics.NOTIFICATION_URGENT) == 1);
		assertEquals(0, kafka.notificationsFor(far.getId(), Topics.NOTIFICATION_URGENT));
		assertEquals("HELPING", sos.updateStatus(id, "HELPING", near.getId()).getStatus());
		assertEquals(20.0, users.findById(sender.getId()).orElseThrow().getLatitude());
	}

	@Test
	@DisplayName("an SOS whose alert was missed is announced later, once, unless it is old or closed")
	void missedSosAlert() throws Exception {
		User near = rider("Near");
		userService.updateLocation(near.getId(), -30.001, 20.001);
		UUID sender = rider("Lan").getId();
		String insert = """
			insert into sos_requests (id, user_id, name, location, latitude, longitude, status, created_at)
			values (?, ?, 'Flat tyre', 'Road', -30.0, 20.0, ?, now() - ?::interval)""";
		UUID missed = UUID.randomUUID();
		jdbc.update(insert, missed, sender, "PENDING", "1 minute");
		jdbc.update(insert, UUID.randomUUID(), sender, "PENDING", "7 hours");
		jdbc.update(insert, UUID.randomUUID(), sender, "RESOLVED", "1 minute");

		assertEquals(List.of(), atOnce(Collections.nCopies(PARALLEL, () -> {
			sosAlerts.retryMissedAlerts();
			return null;
		})));
		eventually(() -> kafka.notificationsFor(near.getId(), Topics.NOTIFICATION_URGENT) == 1);
		assertEquals(1, count("sos_requests where id = ? and alerted_at is not null", missed));
	}

	@Test
	@DisplayName("a chat message is pushed to the phones of everybody in the room but the sender")
	void chatPush() throws Exception {
		UUID sender = rider("Lan").getId();
		UUID friend = rider("Binh").getId();
		UUID room = chat.createGroupRoom(sender, "Trip", null, List.of(friend)).getId();
		chatPush.notifyNewMessage(chat.sendMessage(sender, Message.builder().roomId(room).content("Hi").type("TEXT").build()));

		eventually(() -> kafka.pushesFor(room).size() == 1);
		JsonNode push = kafka.pushesFor(room).getFirst();
		assertEquals("Lan • Trip", push.path("title").asText());
		assertEquals(1, push.path("userIds").size());
		assertEquals(friend.toString(), push.path("userIds").get(0).asText());
	}

	@Test
	@DisplayName("a transfer that is reported several times at once extends Premium once, two orders extend it twice")
	void paymentOnce() throws Exception {
		UUID buyer = rider("Buyer").getId();
		List<String> codes = List.of("WMAAAA2222", "WMBBBB3333");
		orders.deleteAllById(codes);
		codes.forEach(code -> orders.save(SubscriptionOrder.builder().code(code).userId(buyer).planId("MONTHLY").amount(29_000).days(30)
			.status(SubscriptionOrder.PENDING).createdAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600)).build()));

		List<Callable<?>> webhooks = new ArrayList<>();
		for (int i = 0; i < PARALLEL; i++) {
			String code = codes.get(i % 2);
			webhooks.add(() -> {
				premium.handleIncomingTransfer("tx-" + code, 29_000, "CK " + code);
				return null;
			});
		}
		assertEquals(List.of(), atOnce(webhooks));

		Duration left = Duration.between(Instant.now(), memberships.findById(buyer).orElseThrow().getPremiumUntil());
		assertEquals(60, Math.round(left.toHours() / 24.0));
		eventually(() -> requested(buyer) == 2);
		SubscriptionOrder paid = orders.findById(codes.getFirst()).orElseThrow();
		assertEquals("tx-WMAAAA2222", paid.getTransactionId());
		assertNotNull(paid.getPaidAt());
	}

	@Test
	@DisplayName("every follower of a route counts once, and a deleted route takes its follows with it")
	void routeFollows() throws Exception {
		UUID author = rider("Author").getId();
		String id = UUID.randomUUID().toString();
		routeRepository.save(SharedRoute.builder().id(id).authorId(author).name("Prenn").vehicle(VehicleType.MOTORCYCLE)
			.path("p").preview("p").south(11).north(12).west(108).east(109).createdAt(Instant.now()).build());
		List<Callable<?>> follows = new ArrayList<>();
		riders(4).forEach(rider -> {
			follows.add(() -> routes.follow(rider, id));
			follows.add(() -> routes.follow(rider, id));
		});
		assertEquals(List.of(), atOnce(follows));

		assertEquals(4, routes.get(author, id).followCount());
		assertTrue(routes.findNear(author, 11.5, 108.5, 5).stream().anyMatch(route -> route.id().equals(id) && route.mine()));
		assertEquals(1, routes.findMine(author).size());
		routes.delete(author, id);
		assertEquals(0, count("route_follows where route_id = ?", id));
	}

	@Test
	@DisplayName("votes on a traffic report at the same moment all count, and old reports are removed")
	void reportVotes() throws Exception {
		UUID reporter = rider("Reporter").getId();
		double lat = Math.random() * 60;
		double lng = Math.random() * 100;
		UUID report = reports.create(reporter, TrafficReport.Type.FLOOD, lat, lng).id();
		List<Callable<?>> votes = new ArrayList<>();
		riders(PARALLEL).forEach(id -> votes.add(() -> reports.vote(id, report, true)));
		assertEquals(List.of(), atOnce(votes));
		assertEquals(PARALLEL, reportRepository.findById(report).orElseThrow().getConfirmations());

		List<Callable<?>> sameReports = new ArrayList<>();
		riders(PARALLEL).forEach(id -> sameReports.add(() -> reports.create(id, TrafficReport.Type.FLOOD, lat, lng)));
		assertEquals(List.of(), atOnce(sameReports));
		assertEquals(2 * PARALLEL, reportRepository.findById(report).orElseThrow().getConfirmations(), "a second report is a vote");

		jdbc.update("update traffic_reports set expires_at = now() - interval '8 days' where id = ?", report);
		reports.deleteExpired();
		assertFalse(reportRepository.existsById(report));
	}

	@Test
	@DisplayName("rows whose id comes from outside are stored once and can be replaced")
	void assignedIds() {
		UUID a = rider("A").getId();
		UUID b = rider("B").getId();
		String ride = UUID.randomUUID().toString();
		for (double km : new double[] {1000, 2000}) {
			rides.save(RideSession.builder().id(ride).userId(a).vehicle(VehicleType.CAR).startedAt(Instant.now()).endedAt(Instant.now())
				.distanceMeters(km).build());
		}
		assertEquals(2000, rides.findRecent(a).getFirst().getDistanceMeters());

		Trip trip = trips.createTrip(Trip.builder().title("Loop").authorId(a).build());
		trips.createTrip(Trip.builder().id(trip.getId()).title("Longer loop").authorId(a).build());
		assertEquals("Longer loop", trips.getTripById(trip.getId()).orElseThrow().getTitle());

		VehicleCustomDraft draft = garage.saveDraft(a, null, VehicleCustomDraft.builder().brand("BMW").equippedGearIds(List.of("gear-001")).build());
		garage.saveDraft(a, draft.getId(), VehicleCustomDraft.builder().draftName("Mine").equippedGearIds(List.of("gear-002", "gear-003")).build());
		assertEquals(List.of(List.of("gear-002", "gear-003")), garage.getUserDrafts(a).stream().map(VehicleCustomDraft::getEquippedGearIds).toList());
		assertNotNull(garage.getUserDrafts(a).getFirst().getCreatedAt());

		MediaFile file = media.save(MediaFile.builder().fileName("a.jpg").storageProvider("MEGA_PENDING").uploadedByUserId(a).build());
		assertTrue(media.findByStorageProviderIn(List.of("MEGA_PENDING", "MEGA_FAILED")).stream().anyMatch(m -> m.getId().equals(file.getId())));
	}
}
