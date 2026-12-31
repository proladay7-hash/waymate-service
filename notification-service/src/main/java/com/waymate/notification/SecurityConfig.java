package com.waymate.notification;


import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/** Riders sign in at waymate-service. This service only checks the token, with the same JWT_SECRET. */
@Configuration
public class SecurityConfig {

	/** Published in the source code of waymate-service, which refuses it as well. */
	private static final String PUBLIC_EXAMPLE = "WaymateSecretKeyForJwtAuthenticationAdventureRideHub2026!";

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		http
			.csrf(AbstractHttpConfigurer::disable)
			.cors(Customizer.withDefaults())
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(auth -> auth
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers("/actuator/health/**").permitAll()
				.anyRequest().authenticated())
			.oauth2ResourceServer(server -> server
				.jwt(Customizer.withDefaults())
				.authenticationEntryPoint((request, response, e) -> reject(response)));
		return http.build();
	}

	@Bean
	public JwtDecoder jwtDecoder(@Value("${waymate.jwt.secret}") String secret) {
		byte[] key = secret.getBytes(StandardCharsets.UTF_8);
		if (key.length < 32 || PUBLIC_EXAMPLE.equals(secret)) {
			throw new IllegalStateException("Set JWT_SECRET to the same private random value (32+ characters) as waymate-service");
		}
		// waymate-service signs with the strongest algorithm that fits the key
		MacAlgorithm algorithm = key.length >= 64 ? MacAlgorithm.HS512 : key.length >= 48 ? MacAlgorithm.HS384 : MacAlgorithm.HS256;
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HMAC")).macAlgorithm(algorithm).build();
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(),
			new JwtClaimValidator<Object>("exp", exp -> exp != null),
			new JwtClaimValidator<Object>("id", SecurityConfig::isUuid)));
		return decoder;
	}

	private static boolean isUuid(Object id) {
		try {
			return id instanceof String text && UUID.fromString(text) != null;
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	/** Same body as {@link ErrorHandler}, which is not reached by requests stopped here. */
	private static void reject(HttpServletResponse response) throws IOException {
		response.setStatus(HttpStatus.UNAUTHORIZED.value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.getWriter().write("{\"success\":false,\"status\":401,\"error\":\"Unauthorized\",\"code\":\"UNAUTHORIZED\","
			+ "\"message\":\"Please sign in to continue.\"}");
	}

	@Bean
	public CorsConfigurationSource corsConfigurationSource(@Value("${waymate.cors.allowed-origin-patterns}") List<String> origins) {
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOriginPatterns(origins);
		configuration.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
		configuration.setAllowedHeaders(List.of("*"));
		configuration.setAllowCredentials(false);
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", configuration);
		return source;
	}
}
