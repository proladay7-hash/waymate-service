package com.waymate.service.identity;

import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/** Asks Google which account belongs to a sign-in code. */
@Service
@Slf4j
public class GoogleIdentityService {

	/** Account data confirmed by Google. */
	public record GoogleProfile(String email, String name, String picture) {
	}

	private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
	};

	private final RestClient restClient;
	private final GoogleProperties properties;

	@Autowired
	public GoogleIdentityService(GoogleProperties properties) {
		this(RestClient.create(), properties);
	}

	GoogleIdentityService(RestClient restClient, GoogleProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
	}

	/**
	 * @param redirectUri the address the code was issued for
	 * @throws IllegalArgumentException with a message for the rider when Google does not confirm the account
	 */
	public GoogleProfile exchange(String code, String redirectUri) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("code", code);
		form.add("client_id", properties.getClientId());
		form.add("client_secret", properties.getClientSecret());
		form.add("redirect_uri", redirectUri);
		form.add("grant_type", "authorization_code");
		Map<String, Object> account;
		try {
			Map<String, Object> tokens = restClient.post()
				.uri("https://oauth2.googleapis.com/token")
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(form)
				.retrieve()
				.body(JSON);
			account = restClient.get()
				.uri("https://oauth2.googleapis.com/tokeninfo?id_token={token}", text(tokens, "id_token"))
				.retrieve()
				.body(JSON);
		} catch (Exception e) {
			// The message can contain the request address and with it the token.
			log.warn("Google did not accept the sign-in code ({})", e.getClass().getSimpleName());
			throw new IllegalArgumentException("Google could not confirm this account. Please try again.");
		}
		String email = text(account, "email");
		if (!properties.getClientId().equals(text(account, "aud")) || !"true".equalsIgnoreCase(text(account, "email_verified"))
			|| email == null || email.isBlank()) {
			log.warn("Rejected a Google account that is not verified or not meant for this app");
			throw new IllegalArgumentException("The email of this Google account is not verified.");
		}
		return new GoogleProfile(email.trim().toLowerCase(), text(account, "name"), text(account, "picture"));
	}

	private static String text(Map<String, Object> json, String field) {
		return json != null && json.get(field) != null ? json.get(field).toString() : null;
	}
}
