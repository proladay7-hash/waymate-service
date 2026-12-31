package com.waymate.service.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Service bridging chat messages with the WayMate AI Agent (FastAPI / Ollama backend).
 * Detects @WayMate mentions, prompts the agent, and generates responses.
 */
@Service
@Slf4j
public class AiAgentBridgeService {

	@Value("${waymate.ai-agent.base-url:http://localhost:8000}")
	private String aiAgentBaseUrl;

	private final HttpClient httpClient;
	private final ObjectMapper objectMapper;

	private static final Pattern AI_TAG_PATTERN = Pattern.compile("(?i)@(WayMate(?:\\s+(?:AI|Agent))?|AI|Agent)");

	public AiAgentBridgeService() {
		this.objectMapper = new ObjectMapper();
		this.httpClient = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(5))
			.build();
	}

	/**
	 * Check if message text mentions @WayMate, @WayMate AI, or @WayMate Agent.
	 */
	public boolean containsAiMention(String text) {
		if (text == null || text.isBlank()) {
			return false;
		}
		return AI_TAG_PATTERN.matcher(text).find();
	}

	/**
	 * Extract question prompt by removing the @WayMate tag.
	 */
	public String extractAiPrompt(String text) {
		if (text == null) {
			return "Xin chào WayMate AI! Bạn có thể giúp gì cho tôi?";
		}
		Matcher matcher = AI_TAG_PATTERN.matcher(text);
		String cleaned = matcher.replaceAll("").trim();
		if (cleaned.isEmpty() || cleaned.equalsIgnoreCase("agent") || cleaned.equalsIgnoreCase("ai")) {
			return "Xin chào WayMate AI! Bạn có thể giới thiệu về các tính năng và hỗ trợ phượt của mình không?";
		}
		return cleaned;
	}

	/**
	 * Asynchronously call waymate-agent to get an AI response.
	 */
	public String queryAiAgent(String prompt, String sessionId, String userId) {
		try {
			String endpoint = aiAgentBaseUrl.replaceAll("/+$", "") + "/api/chat";
			String safePrompt = (prompt != null && !prompt.isBlank()) ? prompt : "Xin chào WayMate AI!";
			Map<String, Object> payload = new java.util.HashMap<>();
			payload.put("message", safePrompt);
			payload.put("prompt", safePrompt);
			payload.put("session_id", (sessionId != null && !sessionId.isBlank()) ? sessionId : "room_session_" + System.currentTimeMillis());
			payload.put("user_id", (userId != null && !userId.isBlank()) ? userId : "waymate_rider");

			String requestBody = objectMapper.writeValueAsString(payload);

			HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(endpoint))
				.version(HttpClient.Version.HTTP_1_1)
				.timeout(Duration.ofSeconds(45))
				.header("Content-Type", "application/json")
				.header("Accept", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(requestBody))
				.build();

			log.info("Sending prompt to WayMate AI Agent: {}", prompt);
			HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

			if (response.statusCode() >= 200 && response.statusCode() < 300) {
				JsonNode root = objectMapper.readTree(response.body());
				if (root.has("response")) {
					return root.get("response").asText();
				}
			}
			log.warn("WayMate AI Agent returned status {}: {}", response.statusCode(), response.body());
		} catch (Exception e) {
			log.warn("Failed to reach WayMate AI Agent at {}: {}", aiAgentBaseUrl, e.getMessage());
		}

		// Fallback intelligent motorcycle & ride assistant reply if agent is starting
		return generateOfflineAssistantResponse(prompt);
	}

	/** Honest rather than a canned guess: advice about oil or a mountain pass must fit the question. */
	private String generateOfflineAssistantResponse(String prompt) {
		boolean vietnamese = !prompt.chars().allMatch(c -> c < 128);
		return vietnamese
			? "🤖 [WayMate AI]: Trợ lý đang khởi động hoặc tạm thời mất kết nối. Bạn thử hỏi lại sau ít phút nhé!"
			: "🤖 [WayMate AI]: The assistant is starting or temporarily offline. Please ask again in a few minutes!";
	}
}
