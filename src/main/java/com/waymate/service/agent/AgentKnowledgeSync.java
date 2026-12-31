package com.waymate.service.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.premium.PremiumProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Teaches the AI agent what this version of the service can do, on every start.
 *
 * <p>The description is generated from the controllers and the current Premium prices, so it cannot fall
 * behind the code. The agent only accepts it when both sides share {@code AGENT_API_KEY}; without a key the
 * call merely asks the agent to read its own sources again.
 */
@Service
@Slf4j
public class AgentKnowledgeSync {

	private static final int ATTEMPTS = 6;
	private static final Duration RETRY_DELAY = Duration.ofSeconds(10);

	private final RequestMappingHandlerMapping handlerMapping;
	private final PremiumProperties premiumProperties;
	private final ObjectMapper objectMapper;
	private final HttpClient httpClient = HttpClient.newBuilder()
		.version(HttpClient.Version.HTTP_1_1)
		.connectTimeout(Duration.ofSeconds(3))
		.build();

	@Value("${waymate.ai-agent.base-url:http://localhost:8000}")
	private String agentUrl;

	@Value("${waymate.ai-agent.api-key:}")
	private String apiKey;

	public AgentKnowledgeSync(
		@Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping,
		PremiumProperties premiumProperties,
		ObjectMapper objectMapper
	) {
		this.handlerMapping = handlerMapping;
		this.premiumProperties = premiumProperties;
		this.objectMapper = objectMapper;
	}

	@EventListener(ApplicationReadyEvent.class)
	public void teachAgent() {
		// The agent may start later than this service, so retry in the background.
		Thread.ofVirtual().name("agent-sync").start(() -> {
			for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
				try {
					send();
					return;
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				} catch (Exception e) {
					log.debug("AI agent not ready (attempt {}/{}): {}", attempt, ATTEMPTS, e.toString());
				}
				try {
					Thread.sleep(RETRY_DELAY);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				}
			}
			log.warn("AI agent at {} could not be updated; it learns from its own sources when it starts", agentUrl);
		});
	}

	private void send() throws Exception {
		List<Map<String, Object>> entries = describe();
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(agentUrl.replaceAll("/+$", "") + "/api/learn-waymate"))
			.timeout(Duration.ofSeconds(30))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(Map.of("source", "backend", "entries", entries))));
		if (apiKey != null && !apiKey.isBlank()) {
			request.header("X-API-Key", apiKey);
		}
		HttpResponse<String> response = httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() / 100 != 2) {
			throw new IllegalStateException("HTTP " + response.statusCode());
		}
		log.info("AI agent updated with {} backend topics", entries.size());
	}

	/** One entry per controller, plus the current prices. */
	List<Map<String, Object>> describe() {
		Map<String, List<String>> operations = new TreeMap<>();
		handlerMapping.getHandlerMethods().forEach((mapping, method) -> {
			Tag tag = AnnotationUtils.findAnnotation(method.getBeanType(), Tag.class);
			Operation operation = method.getMethodAnnotation(Operation.class);
			if (tag == null || operation == null) {
				return;
			}
			String methods = mapping.getMethodsCondition().getMethods().stream().map(Enum::name).sorted().collect(Collectors.joining("|"));
			mapping.getPatternValues().stream().min(Comparator.comparingInt(String::length)).ifPresent(path ->
				operations.computeIfAbsent(tag.name() + " - " + tag.description(), key -> new ArrayList<>())
					.add("%s (%s %s): %s".formatted(operation.summary(), methods, path, operation.description())));
		});

		List<Map<String, Object>> entries = new ArrayList<>();
		operations.forEach((topic, lines) -> entries.add(Map.of(
			"title", "API: " + topic,
			"content", lines.stream().sorted().collect(Collectors.joining("\n")),
			"category", "api"
		)));
		entries.add(Map.of(
			"title", "Giá gói WayMate Premium",
			"content", premiumProperties.isRequiredForTraffic()
				? premiumProperties.getPlans().stream()
					.map(plan -> "%s: %,d đồng cho %d ngày".formatted(plan.name(), plan.price(), plan.days()).replace(',', '.'))
					.collect(Collectors.joining(". "))
				: "Hiện tại mọi tính năng đều miễn phí.",
			"category", "premium"
		));
		return entries;
	}
}
