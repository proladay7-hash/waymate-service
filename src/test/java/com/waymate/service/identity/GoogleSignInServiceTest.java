package com.waymate.service.identity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.common.CorsProperties;
import com.waymate.service.identity.GoogleIdentityService.GoogleProfile;
import com.waymate.service.identity.GoogleSignInService.Returned;
import com.waymate.service.identity.GoogleSignInService.Started;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GoogleSignInServiceTest {

	private static final String VERIFIER = "a-secret-that-only-this-phone-knows";
	private static final String CHALLENGE = GoogleSignInService.sha256(VERIFIER);
	private static final String APP = "waymate://google-login";
	private static final String PROXY = "https://proxy.example/@me/app";
	private static final GoogleProfile RIDER = new GoogleProfile("rider@gmail.com", "Rider", null);

	private final Map<String, String> store = new HashMap<>();
	private final GoogleProperties properties = new GoogleProperties();
	private final CorsProperties cors = new CorsProperties();
	private final GoogleIdentityService identity = mock(GoogleIdentityService.class);
	private final UserService users = mock(UserService.class);
	private final AuthResponse session = AuthResponse.builder().success(true).token("jwt").build();
	private GoogleSignInService service;

	@BeforeEach
	@SuppressWarnings("unchecked")
	void setUp() {
		StringRedisTemplate redis = mock(StringRedisTemplate.class);
		ValueOperations<String, String> values = mock(ValueOperations.class);
		when(redis.opsForValue()).thenReturn(values);
		when(redis.hasKey(anyString())).thenAnswer(call -> store.containsKey(call.<String>getArgument(0)));
		when(values.get(anyString())).thenAnswer(call -> store.get(call.<String>getArgument(0)));
		when(values.getAndDelete(anyString())).thenAnswer(call -> store.remove(call.<String>getArgument(0)));
		doAnswer(call -> store.put(call.getArgument(0), call.getArgument(1))).when(values).set(anyString(), anyString(), any(Duration.class));

		properties.setClientId("our-app");
		properties.setClientSecret("secret");
		properties.setRedirectUri("https://api.example/api/v1/user/google/callback");
		cors.setAllowedOriginPatterns(List.of("https://waymate.example"));
		when(identity.exchange("google-code", properties.getRedirectUri())).thenReturn(RIDER);
		when(identity.exchange("google-code", PROXY)).thenReturn(RIDER);
		when(users.googleLogin(RIDER)).thenReturn(session);
		service = new GoogleSignInService(properties, identity, users, cors, redis, new ObjectMapper());
	}

	private Started start() {
		return service.start(CHALLENGE, APP, "http://10.0.0.5:8781");
	}

	private static String codeOf(Returned returned) {
		return returned.appUrl().substring(returned.appUrl().indexOf("code=") + 5);
	}

	@Test
	@DisplayName("the whole sign-in works once")
	void signsIn() {
		Started started = start();
		assertTrue(started.url().startsWith("https://accounts.google.com/"));
		assertFalse(started.url().contains("secret"));
		assertTrue(service.finish(started.loginId(), VERIFIER, null).isEmpty(), "still choosing an account");

		Returned returned = service.callback(started.loginId(), "google-code", null);
		assertTrue(returned.redirect());
		assertTrue(returned.appUrl().startsWith(APP + "?code="));

		assertSame(session, service.finish(started.loginId(), VERIFIER, codeOf(returned)).orElseThrow());
		assertThrows(IllegalArgumentException.class, () -> service.finish(started.loginId(), VERIFIER, codeOf(returned)));
	}

	@Test
	@DisplayName("somebody who only knows the link gets no session")
	void protectsSession() {
		Started started = start();
		Returned returned = service.callback(started.loginId(), "google-code", null);
		assertThrows(IllegalArgumentException.class, () -> service.finish(started.loginId(), "wrong", codeOf(returned)));
		assertTrue(service.finish(started.loginId(), VERIFIER, null).isEmpty(), "the browser is on another device");
		assertTrue(service.finish(started.loginId(), VERIFIER, "guess").isEmpty());
	}

	@Test
	@DisplayName("in development Google returns through the proxy and the app only has to ask")
	void usesProxy() {
		properties.setRedirectUri("");
		properties.setExpoProxy(PROXY);
		Started started = service.start(CHALLENGE, "exp://10.0.0.5:8782/--/login", "http://10.0.0.5:8781");
		assertTrue(started.url().startsWith(PROXY + "/start?authUrl="));
		assertTrue(started.url().endsWith("&returnUrl=http%3A%2F%2F10.0.0.5%3A8781%2Fapi%2Fv1%2Fuser%2Fgoogle%2Fcallback"));

		assertFalse(service.callback(started.loginId(), "google-code", null).redirect());
		assertSame(session, service.finish(started.loginId(), VERIFIER, null).orElseThrow());
	}

	@Test
	@DisplayName("a refused sign-in tells the rider why")
	void reportsError() {
		Started started = start();
		Returned returned = service.callback(started.loginId(), null, "access_denied");
		String error = assertThrows(IllegalArgumentException.class,
			() -> service.finish(started.loginId(), VERIFIER, codeOf(returned))).getMessage();
		assertEquals(returned.error(), error);
	}

	@Test
	@DisplayName("a code for an unknown sign-in is ignored")
	void unknownState() {
		assertNull(service.callback("unknown", "google-code", null).appUrl());
		assertThrows(IllegalArgumentException.class, () -> service.finish("unknown", VERIFIER, null));
	}

	@ParameterizedTest
	@ValueSource(strings = {"https://evil.example/x", "exp://1.2.3.4/--/x", "javascript:alert(1)", "https://waymate.example.evil.com", "not a url", ""})
	@DisplayName("the session is never sent to a foreign address")
	void refusesReturnAddress(String url) {
		assertThrows(IllegalArgumentException.class, () -> service.start(CHALLENGE, url, "https://api.example"));
	}

	@Test
	@DisplayName("the website may be returned to, and nothing starts without settings")
	void settings() {
		assertTrue(service.start(CHALLENGE, "https://waymate.example/login", "https://api.example").url().contains("state="));
		properties.setClientSecret("");
		assertThrows(IllegalArgumentException.class, this::start);
	}
}
