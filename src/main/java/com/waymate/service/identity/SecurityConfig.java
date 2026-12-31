package com.waymate.service.identity;

import com.waymate.service.common.CorsProperties;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Every endpoint needs a signed-in rider unless it is listed here as public. New endpoints are therefore
 * protected by default.
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(CorsProperties.class)
@Slf4j
public class SecurityConfig {

	private static final String CUSTOM_GARAGE = "/api/v1/custom-garage/**";

	/** Used before a session exists. */
	private static final String[] PUBLIC_POST = {
		"/api/v1/user/signup",
		"/api/v1/user/signin",
		"/api/v1/user/google/start",
		"/api/v1/user/google/finish",
		"/api/v1/user/forgot-password",
		"/api/v1/user/verify-otp",
		"/api/v1/user/reset-password",
		// Called by SePay, which signs its requests.
		"/api/v1/premium/webhook/sepay"
	};

	private static final String[] PUBLIC_GET = {
		"/api/health",
		"/api/hello",
		// Google sends the browser here.
		"/api/v1/user/google/callback",
		// Published routes. The AI agent learns from them.
		"/api/v1/trips",
		"/api/v1/trips/{id}",
		"/api/v1/premium/plans",
		// Image and video components cannot send a token. The ids are random and never listed.
		"/api/v1/media/{mediaId:[0-9a-fA-F-]{36}}",
		// 3D models, loaded by a page without a token. Closed with the rest while the garage is off.
		"/api/v1/custom-garage/models/{file}",
		"/v3/api-docs/**",
		"/swagger-ui/**",
		"/swagger-ui.html"
	};

	private final CorsProperties corsProperties;
	private final JwtService jwtService;
	private final boolean customGarageEnabled;

	public SecurityConfig(CorsProperties corsProperties, JwtService jwtService,
	                      @Value("${waymate.features.custom-garage:true}") boolean customGarageEnabled) {
		this.corsProperties = corsProperties;
		this.jwtService = jwtService;
		this.customGarageEnabled = customGarageEnabled;
	}

	@Bean
	public PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		http
			.csrf(AbstractHttpConfigurer::disable)
			.cors(Customizer.withDefaults())
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.addFilterBefore(new JwtAuthenticationFilter(jwtService), UsernamePasswordAuthenticationFilter.class)
			.authorizeHttpRequests(auth -> {
				// The first dispatch was already checked; streaming and error pages must not be checked again.
				auth.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll();
				if (!customGarageEnabled) {
					auth.requestMatchers(CUSTOM_GARAGE).denyAll();
				}
				auth.requestMatchers(HttpMethod.POST, PUBLIC_POST).permitAll();
				auth.requestMatchers(HttpMethod.GET, PUBLIC_GET).permitAll();
				// The handshake checks the token itself, see WebSocketAuthInterceptor.
				auth.requestMatchers("/ws/chat").permitAll();
				auth.anyRequest().authenticated();
			})
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint((request, response, ex) -> reject(request, response, HttpStatus.UNAUTHORIZED,
					"UNAUTHORIZED", "Please sign in to continue."))
				.accessDeniedHandler((request, response, ex) -> {
					if (request.getRequestURI().startsWith("/api/v1/custom-garage")) {
						reject(request, response, HttpStatus.FORBIDDEN, "COMING_SOON", "This feature is not open yet.");
					} else {
						reject(request, response, HttpStatus.FORBIDDEN, "FORBIDDEN", "You are not allowed to do this.");
					}
				}));

		return http.build();
	}

	/** Same body as GlobalExceptionHandler, which is not reached by requests stopped in the filter chain. */
	private static void reject(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
	                           String code, String message) throws IOException {
		log.warn("{} {} -> {} {}", request.getMethod(), request.getRequestURI(), status.value(), code);
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.getWriter().write("{\"success\":false,\"status\":%d,\"error\":\"%s\",\"code\":\"%s\",\"message\":\"%s\"}"
			.formatted(status.value(), status.getReasonPhrase(), code, message));
	}

	@Bean
	public CorsConfigurationSource corsConfigurationSource() {
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOriginPatterns(corsProperties.getAllowedOriginPatterns());
		configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
		configuration.setAllowedHeaders(List.of("*"));
		configuration.setExposedHeaders(List.of("*"));
		configuration.setAllowCredentials(false);

		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", configuration);
		return source;
	}
}
