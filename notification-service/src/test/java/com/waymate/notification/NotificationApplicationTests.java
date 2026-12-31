package com.waymate.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole service with a real PostgreSQL, Redis and Kafka, and a stand-in for the push service of Expo. Only
 * runs where RUN_INTEGRATION_TESTS=true (CI).
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class NotificationApplicationTests {

	private static final String SECRET = "only-for-this-test-".repeat(4);
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final List<JsonNode> PUSHED = new CopyOnWriteArrayList<>();
	private static final List<String> FAILED = new CopyOnWriteArrayList<>();
	private static HttpServer expo;

	@Autowired private MockMvc mvc;
	@Autowired private KafkaTemplate<String, String> kafka;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private RedisConnectionFactory redis;

	@DynamicPropertySource
	static void settings(DynamicPropertyRegistry registry) throws Exception {
		expo = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		expo.createContext("/send", exchange -> {
			JsonNode messages = JSON.readTree(exchange.getRequestBody());
			messages.forEach(PUSHED::add);
			StringBuilder tickets = new StringBuilder();
			for (JsonNode message : messages) {
				tickets.append(tickets.isEmpty() ? "" : ",").append(message.path("to").asText().contains("gone")
					? "{\"status\":\"error\",\"details\":{\"error\":\"DeviceNotRegistered\"}}"
					: "{\"status\":\"ok\",\"id\":\"" + UUID.randomUUID() + "\"}");
			}
			byte[] body = ("{\"data\":[" + tickets + "]}").getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		expo.start();
		registry.add("waymate.push.enabled", () -> true);
		registry.add("waymate.push.base-url", () -> "http://127.0.0.1:" + expo.getAddress().getPort());
		registry.add("waymate.jwt.secret", () -> SECRET);
	}

	@AfterAll
	static void stop() {
		expo.stop(0);
	}

	@org.springframework.boot.test.context.TestConfiguration
	static class FailedMessages {
		@KafkaListener(topics = Messages.REQUESTED + Messages.FAILED_SUFFIX, groupId = "test-failed")
		void on(String body) {
			FAILED.add(body);
		}
	}

	/** Signed the way waymate-service does it. */
	private static String token(UUID rider, String secret, Instant expires) {
		return "Bearer " + Jwts.builder().subject("a@example.com").claim("id", rider).claim("avatar", null)
			.issuedAt(new Date()).expiration(Date.from(expires))
			.signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).compact();
	}

	private static String token(UUID rider) {
		return token(rider, SECRET, Instant.now().plusSeconds(600));
	}

	private void send(String topic, String key, String eventId, Object message) throws Exception {
		var record = new ProducerRecord<>(topic, key, message instanceof String text ? text : JSON.writeValueAsString(message));
		record.headers().add(Messages.EVENT_ID, eventId.getBytes(StandardCharsets.UTF_8));
		kafka.send(record).get();
	}

	private static Map<String, Object> like(UUID rider, String text) {
		return Map.of("type", "POST_LIKE", "title", "Lan liked your post", "pushBody", text, "senderId", UUID.randomUUID().toString(),
			"senderName", "Lan", "referenceId", "post-1", "aFieldFromTheFuture", 1,
			"recipients", List.of(Map.of("userId", rider.toString(), "content", text)));
	}

	private int count(UUID rider) {
		return jdbc.queryForObject("select count(*) from notifications where user_id = ?", Integer.class, rider);
	}

	private static List<JsonNode> pushedTo(String device) {
		return PUSHED.stream().filter(p -> p.path("to").asText().equals(device)).toList();
	}

	private static void eventually(BooleanSupplier condition) throws InterruptedException {
		for (int i = 0; i < 300 && !condition.getAsBoolean(); i++) {
			Thread.sleep(50);
		}
		assertTrue(condition.getAsBoolean());
	}

	private String register(UUID rider, String name) throws Exception {
		String device = "ExponentPushToken[" + name + UUID.randomUUID() + "]";
		mvc.perform(post("/api/v1/notifications/push-token").header("Authorization", token(rider)).contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"" + device + "\",\"platform\":\"android\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
		return device;
	}

	@Test
	@DisplayName("a message becomes one notification in the app, one live event and one push, even when it arrives three times")
	void fromKafkaToThePhone() throws Exception {
		UUID rider = UUID.randomUUID();
		String device = register(rider, "phone");
		String gone = register(rider, "gone");
		List<String> live = new CopyOnWriteArrayList<>();
		try (var connection = redis.getConnection()) {
			connection.subscribe((MessageListener) (message, pattern) -> live.add(new String(message.getBody(), StandardCharsets.UTF_8)),
				"waymate:chat:events".getBytes(StandardCharsets.UTF_8));
			String eventId = UUID.randomUUID().toString();
			for (int i = 0; i < 3; i++) {
				send(Messages.REQUESTED, rider.toString(), eventId, like(rider, "Chào bạn 🏍️"));
			}
			send(Messages.REQUESTED, rider.toString(), UUID.randomUUID().toString(), like(rider, "second"));
			eventually(() -> count(rider) == 2 && pushedTo(device).size() == 2 && live.stream().filter(l -> l.contains(rider.toString())).count() == 2);
		}
		JsonNode event = JSON.readTree(live.stream().filter(l -> l.contains(rider.toString())).findFirst().orElseThrow());
		assertEquals("USER_EVENT", event.path("type").asText());
		assertEquals("Chào bạn 🏍️", event.path("payload").path("notification").path("content").asText());
		assertEquals("social-alerts", pushedTo(device).getFirst().path("channelId").asText());
		// Expo said that this phone is gone
		eventually(() -> jdbc.queryForObject("select count(*) from device_tokens where token = ?", Integer.class, gone) == 0);

		mvc.perform(get("/api/v1/notifications").param("userId", rider.toString()).header("Authorization", token(rider)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].content").value("second")).andExpect(jsonPath("$[0].isRead").value(false))
			.andExpect(jsonPath("$[0].createdAt").isString());
		mvc.perform(post("/api/v1/notifications/read-all").param("userId", rider.toString()).header("Authorization", token(rider)))
			.andExpect(status().isOk());
		mvc.perform(get("/api/v1/notifications/unread-count").param("userId", rider.toString()).header("Authorization", token(rider)))
			.andExpect(jsonPath("$.unreadCount").value(0));
	}

	@Test
	@DisplayName("a broken message is put aside and does not hold up the next one")
	void brokenMessage() throws Exception {
		UUID rider = UUID.randomUUID();
		String broken = "not json " + UUID.randomUUID();
		send(Messages.REQUESTED, rider.toString(), UUID.randomUUID().toString(), broken);
		send(Messages.REQUESTED, rider.toString(), UUID.randomUUID().toString(), like(rider, "after"));
		eventually(() -> count(rider) == 1 && FAILED.contains(broken));
	}

	@Test
	@DisplayName("a phone belongs to the account that signed in last, and chat goes only to phones")
	void chatPush() throws Exception {
		UUID first = UUID.randomUUID();
		UUID second = UUID.randomUUID();
		String device = register(first, "shared");
		jdbc.update("update device_tokens set user_id = ? where token = ?", first, device);
		mvc.perform(post("/api/v1/notifications/push-token").header("Authorization", token(second)).contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"" + device + "\",\"platform\":\"ios\"}")).andExpect(status().isOk());

		send(Messages.PUSH, "room", UUID.randomUUID().toString(), Map.of("userIds", List.of(first, second), "title", "Binh",
			"body", "Hi", "data", Map.of("roomId", "room"), "channel", "chat-messages"));
		eventually(() -> pushedTo(device).size() == 1);
		assertEquals("chat-messages", pushedTo(device).getFirst().path("channelId").asText());
		assertEquals(0, count(second));
	}

	@Test
	@DisplayName("a rider only sees and changes their own notifications")
	void onlyOwn() throws Exception {
		UUID rider = UUID.randomUUID();
		String other = token(UUID.randomUUID());
		String id = JSON.readTree(mvc.perform(post("/api/v1/notifications").header("Authorization", token(rider)).contentType(MediaType.APPLICATION_JSON)
			.content("{\"title\":\"Own\",\"content\":\"Text\"}")).andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString()).path("id").asText();

		mvc.perform(get("/api/v1/notifications").param("userId", rider.toString()).header("Authorization", other))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
		mvc.perform(post("/api/v1/notifications/" + id + "/read").header("Authorization", other)).andExpect(status().isForbidden());
		mvc.perform(post("/api/v1/notifications/" + id + "/read").header("Authorization", token(rider)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.isRead").value(true));
		mvc.perform(get("/api/v1/notifications").header("Authorization", other)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.success").value(false));
	}

	@Test
	@DisplayName("missing, forged and expired tokens are refused")
	void tokens() throws Exception {
		UUID rider = UUID.randomUUID();
		for (String bad : List.of("Bearer x", token(rider, "another-secret-".repeat(5), Instant.now().plusSeconds(600)),
			token(rider, SECRET, Instant.now().minusSeconds(600)))) {
			mvc.perform(get("/api/v1/notifications/unread-count").param("userId", rider.toString()).header("Authorization", bad))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"/api/v1/notifications", "/actuator/env", "/anything"})
	@DisplayName("everything but the health check needs a session")
	void needsSession(String path) throws Exception {
		mvc.perform(get(path)).andExpect(status().isUnauthorized());
		mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
	}
}
