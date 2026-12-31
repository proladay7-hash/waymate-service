package com.waymate.service.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Turns a valid {@code Authorization: Bearer} token into the signed-in rider, whose id becomes the principal.
 * A missing or bad token is not an error here: {@code SecurityConfig} decides which paths need a rider.
 *
 * <p>Not a Spring bean on purpose. Spring Boot would also register it outside the security chain.
 */
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

	private final JwtService jwtService;

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
		throws ServletException, IOException {
		BearerTokens.fromHeader(request.getHeader(HttpHeaders.AUTHORIZATION))
			.flatMap(jwtService::findSession)
			.ifPresent(session -> {
				SecurityContext context = SecurityContextHolder.createEmptyContext();
				context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(session.userId(), null, List.of()));
				SecurityContextHolder.setContext(context);
			});
		chain.doFilter(request, response);
	}
}
