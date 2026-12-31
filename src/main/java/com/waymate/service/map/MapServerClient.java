package com.waymate.service.map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.common.UpstreamException;
import com.waymate.service.traffic.TrafficProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** HTTP and cache access shared by the map services. Nothing about the rider is sent to the map servers. */
@Component
@RequiredArgsConstructor
@Slf4j
public class MapServerClient {

	private final MapProperties properties;
	private final TrafficProperties trafficProperties;
	private final ObjectMapper objectMapper;
	private final StringRedisTemplate redis;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

	/** @param status HTTP status; a 4xx body explains what is wrong with the request */
	record Answer(int status, JsonNode body) {
	}

	Answer get(String url) {
		return send(HttpRequest.newBuilder(URI.create(url)).GET());
	}

	Answer post(String url, JsonNode body) {
		return send(HttpRequest.newBuilder(URI.create(url))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body.toString())));
	}

	private Answer send(HttpRequest.Builder request) {
		HttpRequest built = request.timeout(properties.getTimeout()).header("User-Agent", trafficProperties.getUserAgent()).build();
		String host = built.uri().getHost();
		try {
			HttpResponse<byte[]> response = http.send(built, HttpResponse.BodyHandlers.ofByteArray());
			if (response.statusCode() >= 500 || response.statusCode() == 429) {
				throw new IOException("HTTP " + response.statusCode());
			}
			return new Answer(response.statusCode(), objectMapper.readTree(response.body()));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new UpstreamException("The map service was interrupted. Please try again.");
		} catch (IOException e) {
			log.warn("Map server {} failed: {}", host, e.toString());
			throw new UpstreamException("The map service is busy. Please try again in a moment.");
		}
	}

	<T> Optional<T> readCache(String key, Class<T> type) {
		try {
			String json = redis.opsForValue().get(key);
			return json == null ? Optional.empty() : Optional.of(objectMapper.readValue(json, type));
		} catch (Exception e) {
			log.warn("Could not read {} from Redis: {}", key, e.getMessage());
			return Optional.empty();
		}
	}

	void writeCache(String key, Object value, Duration ttl) {
		try {
			redis.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
		} catch (Exception e) {
			log.warn("Could not store {} in Redis: {}", key, e.getMessage());
		}
	}
}
