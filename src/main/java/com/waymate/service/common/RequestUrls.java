package com.waymate.service.common;

import jakarta.servlet.http.HttpServletRequest;

/** Builds the public base URL of this service, honouring reverse-proxy headers (Nginx, Ingress). */
public final class RequestUrls {

	private RequestUrls() {
	}

	public static String baseUrl(HttpServletRequest request) {
		if (request == null) {
			return "";
		}
		String forwardedProto = request.getHeader("X-Forwarded-Proto");
		String scheme = forwardedProto != null && !forwardedProto.isBlank() ? forwardedProto : request.getScheme();
		String forwardedHost = request.getHeader("X-Forwarded-Host");
		if (forwardedHost != null && !forwardedHost.isBlank()) {
			return scheme + "://" + forwardedHost;
		}
		int port = request.getServerPort();
		boolean defaultPort = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
		return scheme + "://" + request.getServerName() + (defaultPort ? "" : ":" + port);
	}
}
