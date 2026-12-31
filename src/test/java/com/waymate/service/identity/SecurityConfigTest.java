package com.waymate.service.identity;

import jakarta.servlet.Filter;
import java.security.Principal;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Runs the real filter chain in front of a controller that answers every path. */
class SecurityConfigTest {

	@RestController
	@EnableWebMvc
	static class AnswersEverything {

		@RequestMapping("/**")
		String answer(Principal principal) {
			return principal != null ? principal.getName() : "anonymous";
		}
	}

	private static final UUID RIDER = UUID.randomUUID();
	private static AnnotationConfigWebApplicationContext context;
	private static MockMvc mvc;
	private static String token;

	private static AnnotationConfigWebApplicationContext start(String... properties) {
		AnnotationConfigWebApplicationContext started = new AnnotationConfigWebApplicationContext();
		started.setServletContext(new MockServletContext());
		TestPropertyValues.of(properties).and("waymate.jwt.secret=unit-test-secret-unit-test-secret-1234").applyTo(started);
		started.register(SecurityConfig.class, JwtService.class, AnswersEverything.class);
		started.refresh();
		return started;
	}

	private static MockMvc mvcOf(AnnotationConfigWebApplicationContext started) {
		return MockMvcBuilders.webAppContextSetup(started)
			.addFilters(started.getBean("springSecurityFilterChain", Filter.class)).build();
	}

	@BeforeAll
	static void start() {
		context = start(new String[0]);
		mvc = mvcOf(context);
		token = "Bearer " + context.getBean(JwtService.class).generateToken(User.builder().id(RIDER).email("a@b.c").build());
	}

	@AfterAll
	static void stop() {
		context.close();
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"/api/v1/friends/search", "/api/v1/user/me", "/api/v1/user/email/a@b.c", "/api/v1/chat/rooms", "/api/v1/notifications",
		"/api/v1/posts", "/api/v1/sos/active", "/api/v1/vehicle", "/api/v1/maintenance", "/api/v1/media/status",
		"/api/v1/premium/me", "/api/v1/map/routes", "/api/v1/map/search", "/api/v1/custom-garage/models", "/api/v1/something-new", "/actuator/env"
	})
	@DisplayName("private and unknown paths need a session")
	void privatePaths(String path) throws Exception {
		mvc.perform(get(path)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		mvc.perform(get(path).header("Authorization", "Bearer forged.token.here")).andExpect(status().isUnauthorized());
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"/api/health", "/api/v1/user/google/callback", "/api/v1/trips", "/api/v1/trips/trip-1", "/api/v1/premium/plans",
		"/api/v1/media/7f1d3c2a-1111-2222-3333-444455556666", "/ws/chat"
	})
	@DisplayName("public reads work without a session")
	void publicPaths(String path) throws Exception {
		mvc.perform(get(path)).andExpect(status().isOk()).andExpect(content().string("anonymous"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"signup", "signin", "google/start", "google/finish", "forgot-password", "verify-otp", "reset-password"})
	@DisplayName("signing in works without a session, but only as POST")
	void loginPaths(String action) throws Exception {
		mvc.perform(post("/api/v1/user/" + action)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/user/" + action)).andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("a valid token makes its rider the principal")
	void validToken() throws Exception {
		mvc.perform(get("/api/v1/user/me").header("Authorization", token))
			.andExpect(status().isOk()).andExpect(content().string(RIDER.toString()));
		mvc.perform(post("/api/v1/trips").header("Authorization", token)).andExpect(status().isOk());
		mvc.perform(post("/api/v1/trips")).andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("the 3D garage is open: models for everybody, parts and builds for signed-in riders")
	void customGarageOpen() throws Exception {
		mvc.perform(get("/api/v1/custom-garage/models/yamaha-r3-v4.glb")).andExpect(status().isOk());
		for (String path : new String[]{"/api/v1/custom-garage/shop-gears", "/api/v1/custom-garage/drafts"}) {
			mvc.perform(get(path)).andExpect(status().isUnauthorized());
			mvc.perform(get(path).header("Authorization", token)).andExpect(status().isOk());
		}
	}

	@Test
	@DisplayName("the 3D garage can be closed with one setting")
	void customGarageClosed() throws Exception {
		try (AnnotationConfigWebApplicationContext closed = start("waymate.features.custom-garage=false")) {
			MockMvc closedMvc = mvcOf(closed);
			for (String path : new String[]{"/api/v1/custom-garage/shop-gears", "/api/v1/custom-garage/models/yamaha-r3-v4.glb", "/api/v1/custom-garage/drafts"}) {
				closedMvc.perform(post(path).header("Authorization", token))
					.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COMING_SOON"));
			}
		}
	}

	@Test
	@DisplayName("browser preflight requests pass without a token")
	void preflight() throws Exception {
		mvc.perform(options("/api/v1/posts").header("Origin", "http://localhost:8081")
			.header("Access-Control-Request-Method", "POST")
			.header("Access-Control-Request-Headers", "authorization,content-type")).andExpect(status().isOk());
	}
}
