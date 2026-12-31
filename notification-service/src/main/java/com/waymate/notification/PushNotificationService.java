package com.waymate.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Delivers notifications to phones through the Expo Push Service (which forwards to FCM and APNs), so they
 * arrive even when the app is closed.
 *
 * <p>Sending is asynchronous and never throws to the caller: a push failure must not fail the like,
 * comment, message or SOS that triggered it. Tokens reported as {@code DeviceNotRegistered}, immediately or
 * in the delivery receipt some minutes later, are deleted.
 */
@Service
@Slf4j
public class PushNotificationService {

	/** Android channel ids; they must match the channels created in the mobile app. */
	public enum Channel {
		SOS("emergency-sos"),
		CHAT("chat-messages"),
		SOCIAL("social-alerts");

		private final String id;

		Channel(String id) {
			this.id = id;
		}

		static Channel of(String id) {
			return Arrays.stream(values()).filter(channel -> channel.id.equals(id)).findFirst().orElse(SOCIAL);
		}

		public String id() {
			return id;
		}
	}

	private static final Pattern EXPO_TOKEN = Pattern.compile("^Expo(nent)?PushToken\\[[^\\]]+]$");
	private static final int MAX_BATCH = 100;
	private static final int MAX_RECEIPTS = 1000;
	private static final int MAX_ATTEMPTS = 3;
	private static final int MAX_BODY_LENGTH = 500;
	private static final Duration RECEIPT_DELAY = Duration.ofMinutes(15);
	private static final String RECEIPTS_KEY = "push:receipts";
	private static final String DEVICE_NOT_REGISTERED = "DeviceNotRegistered";

	private final DeviceTokenRepository deviceTokenRepository;
	private final StringRedisTemplate redisTemplate;
	private final ObjectMapper objectMapper;
	private final Executor executor;
	private final HttpClient httpClient;

	@Value("${waymate.push.enabled:true}")
	private boolean enabled = true;

	@Value("${waymate.push.base-url:https://exp.host/--/api/v2/push}")
	private String baseUrl = "https://exp.host/--/api/v2/push";

	@Value("${waymate.push.access-token:}")
	private String accessToken = "";

	public PushNotificationService(
		DeviceTokenRepository deviceTokenRepository,
		StringRedisTemplate redisTemplate,
		ObjectMapper objectMapper,
		@Qualifier("pushExecutor") Executor executor
	) {
		this.deviceTokenRepository = deviceTokenRepository;
		this.redisTemplate = redisTemplate;
		this.objectMapper = objectMapper;
		this.executor = executor;
		this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	}

	public void registerToken(UUID userId, String token, String platform) {
		if (userId == null || token == null || !EXPO_TOKEN.matcher(token.trim()).matches()) {
			throw new IllegalArgumentException("A valid Expo push token is required");
		}
		deviceTokenRepository.register(token.trim(), userId, platform);
		log.info("Registered {} push device for user {}", platform, userId);
	}

	public void unregisterToken(UUID userId, String token) {
		if (userId == null || token == null || token.isBlank()) {
			return;
		}
		deviceTokenRepository.deleteForUser(token.trim(), userId);
		log.info("Unregistered push device for user {}", userId);
	}

	/** Queues a notification for every device of the given users and returns immediately. */
	public void sendToUsers(Collection<UUID> userIds, String title, String body, Map<String, ?> data, Channel channel) {
		if (!enabled || userIds == null || userIds.isEmpty()) {
			return;
		}
		List<UUID> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
		Map<String, Object> payload = new HashMap<>();
		if (data != null) {
			data.forEach((key, value) -> {
				if (key != null && value != null) {
					payload.put(key, value);
				}
			});
		}
		executor.execute(() -> deliver(ids, title, body, payload, channel));
	}

	private void deliver(List<UUID> userIds, String title, String body, Map<String, Object> data, Channel channel) {
		try {
			List<String> tokens = deviceTokenRepository.findByUserIdIn(userIds).stream().map(DeviceToken::getToken).toList();
			if (tokens.isEmpty()) {
				log.debug("No push devices for {} user(s)", userIds.size());
				return;
			}
			for (int from = 0; from < tokens.size(); from += MAX_BATCH) {
				sendBatch(tokens.subList(from, Math.min(from + MAX_BATCH, tokens.size())), title, body, data, channel);
			}
		} catch (Exception e) {
			log.error("Push delivery failed on channel {}", channel.id(), e);
		}
	}

	private void sendBatch(List<String> tokens, String title, String body, Map<String, Object> data, Channel channel) {
		List<Map<String, Object>> messages = new ArrayList<>(tokens.size());
		for (String token : tokens) {
			Map<String, Object> message = new HashMap<>();
			message.put("to", token);
			message.put("title", title != null ? title : "WayMate");
			message.put("body", truncate(body));
			message.put("data", data);
			message.put("sound", "default");
			message.put("priority", "high");
			message.put("channelId", channel.id());
			messages.add(message);
		}

		JsonNode tickets = post("/send", messages).path("data");
		int accepted = 0;
		for (int i = 0; i < tokens.size() && i < tickets.size(); i++) {
			JsonNode ticket = tickets.get(i);
			if ("ok".equals(ticket.path("status").asText())) {
				accepted++;
				rememberReceipt(ticket.path("id").asText(""), tokens.get(i));
			} else {
				handleDeliveryError(ticket, tokens.get(i));
			}
		}
		log.info("Push [{}]: {}/{} accepted", channel.id(), accepted, tokens.size());
	}

	/** Asks Expo what happened to messages sent at least 15 minutes ago and drops dead devices. */
	@Scheduled(fixedDelay = 15 * 60_000L, initialDelay = 5 * 60_000L)
	public void checkReceipts() {
		if (!enabled) {
			return;
		}
		try {
			long dueBefore = Instant.now().minus(RECEIPT_DELAY).toEpochMilli();
			Set<String> due = redisTemplate.opsForZSet().rangeByScore(RECEIPTS_KEY, 0, dueBefore, 0, MAX_RECEIPTS);
			if (due == null || due.isEmpty()) {
				return;
			}
			Map<String, String> tokenByTicket = new HashMap<>();
			due.forEach(entry -> {
				int separator = entry.indexOf('|');
				if (separator > 0) {
					tokenByTicket.put(entry.substring(0, separator), entry.substring(separator + 1));
				}
			});
			JsonNode receipts = post("/getReceipts", Map.of("ids", tokenByTicket.keySet())).path("data");
			tokenByTicket.forEach((ticket, token) -> {
				JsonNode receipt = receipts.path(ticket);
				if ("error".equals(receipt.path("status").asText())) {
					handleDeliveryError(receipt, token);
				}
			});
			redisTemplate.opsForZSet().remove(RECEIPTS_KEY, due.toArray());
		} catch (Exception e) {
			log.warn("Could not check push receipts: {}", e.getMessage());
		}
	}

	private void rememberReceipt(String ticketId, String token) {
		if (ticketId.isBlank()) {
			return;
		}
		try {
			redisTemplate.opsForZSet().add(RECEIPTS_KEY, ticketId + "|" + token, Instant.now().toEpochMilli());
			// Expo forgets receipts after 24 hours, so older entries are useless.
			redisTemplate.expire(RECEIPTS_KEY, Duration.ofHours(24));
		} catch (Exception e) {
			log.debug("Receipt not tracked: {}", e.getMessage());
		}
	}

	private void handleDeliveryError(JsonNode result, String token) {
		String error = result.path("details").path("error").asText("");
		if (DEVICE_NOT_REGISTERED.equals(error)) {
			deviceTokenRepository.forget(token);
			log.info("Removed a push device that is no longer registered");
		} else {
			log.warn("Push rejected: {} {}", error, result.path("message").asText(""));
		}
	}

	private JsonNode post(String path, Object body) {
		try {
			HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
				.timeout(Duration.ofSeconds(15))
				.header("Content-Type", "application/json")
				.header("Accept", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
			if (accessToken != null && !accessToken.isBlank()) {
				builder.header("Authorization", "Bearer " + accessToken.trim());
			}
			HttpRequest request = builder.build();
			for (int attempt = 1; ; attempt++) {
				HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
				int status = response.statusCode();
				if (status / 100 == 2) {
					return objectMapper.readTree(response.body());
				}
				boolean retryable = status == 429 || status >= 500;
				if (!retryable || attempt >= MAX_ATTEMPTS) {
					throw new IllegalStateException("Expo push service answered HTTP " + status + ": " + truncate(response.body()));
				}
				Thread.sleep(500L << attempt);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Push request interrupted", e);
		} catch (java.io.IOException e) {
			throw new IllegalStateException("Could not reach the Expo push service", e);
		}
	}

	private static String truncate(String text) {
		if (text == null) {
			return "";
		}
		return text.length() <= MAX_BODY_LENGTH ? text : text.substring(0, MAX_BODY_LENGTH - 1) + "…";
	}
}
