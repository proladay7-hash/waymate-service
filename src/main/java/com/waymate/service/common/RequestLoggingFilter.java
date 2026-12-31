package com.waymate.service.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logs one line per API call (method, path, status, duration) and tags every log line written during the
 * call with a request id, returned as {@code X-Request-Id}. Query strings are never logged because they
 * can contain GPS positions and user ids.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class RequestLoggingFilter extends OncePerRequestFilter {

	private static final String REQUEST_ID = "requestId";
	private static final long SLOW_REQUEST_MS = 2000;

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = request.getRequestURI();
		return path == null || !path.startsWith("/api/") || path.equals("/api/health");
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
		throws ServletException, IOException {
		String requestId = UUID.randomUUID().toString().substring(0, 8);
		long start = System.nanoTime();
		MDC.put(REQUEST_ID, requestId);
		response.setHeader("X-Request-Id", requestId);
		try {
			chain.doFilter(request, response);
		} finally {
			long ms = (System.nanoTime() - start) / 1_000_000;
			if (ms >= SLOW_REQUEST_MS) {
				log.warn("SLOW {} {} -> {} in {} ms", request.getMethod(), request.getRequestURI(), response.getStatus(), ms);
			} else {
				log.info("{} {} -> {} in {} ms", request.getMethod(), request.getRequestURI(), response.getStatus(), ms);
			}
			MDC.remove(REQUEST_ID);
		}
	}
}
