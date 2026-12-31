package com.waymate.service.agent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AiAgentBridgeServiceTest {

	private AiAgentBridgeService bridgeService;

	@BeforeEach
	void setUp() {
		bridgeService = new AiAgentBridgeService();
	}

	@Test
	@DisplayName("containsAiMention returns true for @WayMate, @AI, @Agent")
	void containsAiMention_TrueCases() {
		assertTrue(bridgeService.containsAiMention("@WayMate how is the weather in Da Lat?"));
		assertTrue(bridgeService.containsAiMention("@waymate what is my tire pressure recommendation?"));
		assertTrue(bridgeService.containsAiMention("@AI help me check chain slack"));
		assertTrue(bridgeService.containsAiMention("@WayMate AI suggest me a scenic route"));
		assertTrue(bridgeService.containsAiMention("@Agent what is my next oil change date?"));
	}

	@Test
	@DisplayName("containsAiMention returns false for normal chat messages without AI mention")
	void containsAiMention_FalseCases() {
		assertFalse(bridgeService.containsAiMention("Hey riders, who is joining the weekend trip?"));
		assertFalse(bridgeService.containsAiMention("See you at 6am tomorrow at Petro station"));
		assertFalse(bridgeService.containsAiMention(null));
		assertFalse(bridgeService.containsAiMention(""));
	}

	@Test
	@DisplayName("extractAiPrompt cleans out @WayMate tag and trims prompt")
	void extractAiPrompt_CleansTag() {
		String prompt = bridgeService.extractAiPrompt("@WayMate How to adjust rear suspension preload?");
		assertEquals("How to adjust rear suspension preload?", prompt);

		String prompt2 = bridgeService.extractAiPrompt("@WayMate AI recommend top 3 helmet brands in 2026");
		assertEquals("recommend top 3 helmet brands in 2026", prompt2);
	}

	@Test
	@DisplayName("extractAiPrompt returns default greeting when text is null")
	void extractAiPrompt_NullFallback() {
		String prompt = bridgeService.extractAiPrompt(null);
		assertNotNull(prompt);
		assertTrue(prompt.contains("WayMate AI"));
	}
}

