package com.waymate.service.identity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.common.CorsProperties;
import com.waymate.service.identity.GoogleIdentityService.GoogleProfile;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.cors.CorsConfiguration;

/**
 * Google sign-in run by the server, so that the client secret never leaves it.
 *
 * <ol>
 *   <li>{@link #start}: the app sends the hash of a random verifier and opens the returned address.</li>
 *   <li>{@link #callback}: Google sends the browser here with a code, which is exchanged for the account.</li>
 *   <li>{@link #finish}: the app shows the verifier and receives its session.</li>
 * </ol>
 *
 * <p>Google only returns to public HTTPS addresses. With {@code waymate.oauth2.google.redirect-uri} it returns
 * here directly. During development on a local network it returns through the Expo proxy instead.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GoogleSignInService {

	public static final String CALLBACK_PATH = "/api/v1/user/google/callback";

	private static final Duration ATTEMPT_TTL = Duration.ofMinutes(10);
	private static final Duration RESULT_TTL = Duration.ofMinutes(5);
	private static final String ATTEMPT_KEY = "google:attempt:";
	private static final String RESULT_KEY = "google:result:";
	private static final Pattern SHA_256_BASE64URL = Pattern.compile("[A-Za-z0-9_-]{43}");
	private static final Pattern LOCAL_ADDRESS = Pattern.compile("(127|10|192\\.168|172\\.(1[6-9]|2\\d|3[01]))(\\.\\d{1,3}){2,3}");
	private static final Set<String> APP_SCHEMES = Set.of("waymate");
	/** Expo Go. Any Expo project can use these, so they are not accepted in production. */
	private static final Set<String> DEVELOPMENT_SCHEMES = Set.of("waymate", "exp", "exps");

	private final GoogleProperties properties;
	private final GoogleIdentityService googleIdentity;
	private final UserService userService;
	private final CorsProperties corsProperties;
	private final StringRedisTemplate redis;
	private final ObjectMapper objectMapper;
	private final SecureRandom random = new SecureRandom();

	public record Started(String loginId, String url) {
	}

	/** Where the browser goes after Google. {@code error} is a message for the rider, or null. */
	public record Returned(String appUrl, boolean redirect, String error) {
	}

	record Attempt(String challenge, String returnUrl, String redirectUri) {
	}

	/** @param code sent through the browser to the app. It proves that both are on the same device. */
	record Result(String challenge, String code, boolean codeRequired, GoogleProfile profile, String error) {
	}

	/**
	 * @param challenge  base64url SHA-256 of the verifier that only this app knows
	 * @param returnUrl  address that opens the app again
	 * @param serverUrl  address under which the phone reaches this server
	 */
	public Started start(String challenge, String returnUrl, String serverUrl) {
		if (challenge == null || !SHA_256_BASE64URL.matcher(challenge).matches()) {
			throw new IllegalArgumentException("challenge must be a base64url SHA-256 hash");
		}
		if (!isAllowedReturn(returnUrl)) {
			throw new IllegalArgumentException("This return address is not allowed");
		}
		if (!properties.isConfigured()) {
			log.error("Google sign-in refused: client id, client secret or redirect address is not configured");
			throw new IllegalArgumentException("Google sign-in is not available right now. Please use your email and password.");
		}
		String loginId = randomToken();
		String redirectUri = properties.usesProxy() ? properties.getExpoProxy() : properties.getRedirectUri();
		write(ATTEMPT_KEY + loginId, new Attempt(challenge, returnUrl, redirectUri), ATTEMPT_TTL);

		String googleUrl = "https://accounts.google.com/o/oauth2/v2/auth?response_type=code&prompt=select_account"
			+ "&client_id=" + encode(properties.getClientId())
			+ "&redirect_uri=" + encode(redirectUri)
			+ "&scope=" + encode("openid email profile")
			+ "&state=" + loginId;
		String url = properties.usesProxy()
			? redirectUri + "/start?authUrl=" + encode(googleUrl) + "&returnUrl=" + encode(serverUrl + CALLBACK_PATH)
			: googleUrl;
		return new Started(loginId, url);
	}

	public Returned callback(String loginId, String googleCode, String googleError) {
		Attempt attempt = take(ATTEMPT_KEY + loginId, Attempt.class).orElse(null);
		if (attempt == null) {
			return new Returned(null, false, "This sign-in has expired. Please go back to WayMate and try again.");
		}
		GoogleProfile profile = null;
		String error = null;
		if (googleCode == null || googleCode.isBlank()) {
			log.info("Google sign-in ended without an account: {}", googleError);
			error = "access_denied".equals(googleError)
				? "Google did not allow this account to sign in, or the sign-in was cancelled."
				: "Google sign-in was not completed. Please try again.";
		} else {
			try {
				profile = googleIdentity.exchange(googleCode, attempt.redirectUri());
			} catch (IllegalArgumentException e) {
				error = e.getMessage();
			}
		}
		String code = randomToken();
		write(RESULT_KEY + loginId, new Result(attempt.challenge(), code, !properties.usesProxy(), profile, error), RESULT_TTL);
		String separator = attempt.returnUrl().contains("?") ? "&" : "?";
		return new Returned(attempt.returnUrl() + separator + "code=" + code, !properties.usesProxy(), error);
	}

	/**
	 * @param code the code from the return address, or null when the browser did not open the app by itself
	 * @return empty while the rider is still choosing an account
	 */
	public Optional<AuthResponse> finish(String loginId, String verifier, String code) {
		String key = RESULT_KEY + loginId;
		Result result = read(key, Result.class).orElse(null);
		if (result == null) {
			if (Boolean.TRUE.equals(redis.hasKey(ATTEMPT_KEY + loginId))) {
				return Optional.empty();
			}
			throw new IllegalArgumentException("This sign-in has expired. Please try again.");
		}
		if (verifier == null || !same(result.challenge(), sha256(verifier))) {
			throw new IllegalArgumentException("This sign-in belongs to another device.");
		}
		// Without this check, a stranger could send a rider a sign-in link and collect the session.
		if (result.codeRequired() && (code == null || !same(result.code(), code))) {
			return Optional.empty();
		}
		if (take(key, Result.class).isEmpty()) {
			throw new IllegalArgumentException("This sign-in was already used. Please try again.");
		}
		if (result.profile() == null) {
			throw new IllegalArgumentException(result.error());
		}
		return Optional.of(userService.googleLogin(result.profile()));
	}

	private boolean isAllowedReturn(String returnUrl) {
		if (returnUrl == null || returnUrl.length() > 500) {
			return false;
		}
		try {
			URI uri = URI.create(returnUrl);
			String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase() : "";
			if (scheme.equals("http") || scheme.equals("https")) {
				return uri.getHost() != null && uri.getUserInfo() == null
					&& (isKnownWebsite(scheme + "://" + uri.getRawAuthority()) || properties.usesProxy() && isLocal(uri.getHost()));
			}
			return (properties.usesProxy() ? DEVELOPMENT_SCHEMES : APP_SCHEMES).contains(scheme);
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	/** "*" does not count: the code in the return address opens the session, so it must not reach just any website. */
	private boolean isKnownWebsite(String origin) {
		CorsConfiguration cors = new CorsConfiguration();
		cors.setAllowedOriginPatterns(corsProperties.getAllowedOriginPatterns().stream().filter(pattern -> !pattern.equals("*")).toList());
		return cors.checkOrigin(origin) != null;
	}

	/** This computer or the home network, for development. */
	private static boolean isLocal(String host) {
		return host.equals("localhost") || LOCAL_ADDRESS.matcher(host).matches();
	}

	private String randomToken() {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private void write(String key, Object value, Duration ttl) {
		try {
			redis.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
	}

	private <T> Optional<T> read(String key, Class<T> type) {
		return parse(redis.opsForValue().get(key), type);
	}

	/** Reads and deletes in one step, so that nothing can be used twice. */
	private <T> Optional<T> take(String key, Class<T> type) {
		return parse(redis.opsForValue().getAndDelete(key), type);
	}

	private <T> Optional<T> parse(String json, Class<T> type) {
		if (json == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(objectMapper.readValue(json, type));
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
	}

	static String sha256(String value) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static boolean same(String a, String b) {
		return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}
}
