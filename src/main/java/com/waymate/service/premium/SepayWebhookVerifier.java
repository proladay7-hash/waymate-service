package com.waymate.service.premium;

import com.waymate.service.common.UnauthorizedException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Proves that a payment webhook really comes from SePay. Without this check anybody could post a fake
 * payment, so requests are refused when no credential is configured.
 */
@Component
@RequiredArgsConstructor
public class SepayWebhookVerifier {

	private static final long MAX_CLOCK_SKEW_SECONDS = 300;
	private static final String SIGNATURE_PREFIX = "sha256=";

	private final PremiumProperties properties;

	public void verify(String rawBody, String authorization, String signature, String timestamp) {
		String secret = properties.getSepay().getWebhookSecret();
		String apiKey = properties.getSepay().getApiKey();
		boolean trusted;
		if (secret != null && !secret.isBlank()) {
			trusted = isFresh(timestamp) && signature != null
				&& constantTimeEquals(signature, SIGNATURE_PREFIX + hmac(secret, timestamp + "." + rawBody));
		} else if (apiKey != null && !apiKey.isBlank()) {
			trusted = authorization != null && constantTimeEquals(authorization, "Apikey " + apiKey);
		} else {
			throw new UnauthorizedException("Payment webhook credentials are not configured");
		}
		if (!trusted) {
			throw new UnauthorizedException("Invalid webhook signature");
		}
	}

	private static boolean isFresh(String timestamp) {
		try {
			return Math.abs(Instant.now().getEpochSecond() - Long.parseLong(timestamp)) <= MAX_CLOCK_SKEW_SECONDS;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	static String hmac(String secret, String data) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("HMAC-SHA256 is not available", e);
		}
	}

	private static boolean constantTimeEquals(String a, String b) {
		return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
	}
}
