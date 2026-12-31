package com.waymate.service.identity;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GoogleIdentityServiceTest {

	private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
	private MockRestServiceServer google;
	private GoogleIdentityService service;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder();
		google = MockRestServiceServer.bindTo(builder).build();
		GoogleProperties properties = new GoogleProperties();
		properties.setClientId("our-app");
		properties.setClientSecret("secret");
		service = new GoogleIdentityService(builder.build(), properties);
	}

	private void codeAccepted(String account) {
		google.expect(requestTo(TOKEN_URL))
			.andExpect(content().string(Matchers.allOf(Matchers.containsString("code=the-code"), Matchers.containsString("grant_type=authorization_code"))))
			.andRespond(withSuccess("{\"id_token\":\"id\"}", MediaType.APPLICATION_JSON));
		google.expect(requestTo(Matchers.containsString("tokeninfo?id_token=id"))).andRespond(withSuccess(account, MediaType.APPLICATION_JSON));
	}

	@Test
	@DisplayName("a code is exchanged for the account confirmed by Google")
	void exchangesCode() {
		codeAccepted("{\"aud\":\"our-app\",\"email\":\"Rider@Gmail.com\",\"email_verified\":\"true\",\"name\":\"Rider\"}");
		assertEquals("rider@gmail.com", service.exchange("the-code", "https://waymate.example/cb").email());
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"{\"aud\":\"other-app\",\"email\":\"rider@gmail.com\",\"email_verified\":\"true\"}",
		"{\"aud\":\"our-app\",\"email\":\"rider@gmail.com\",\"email_verified\":\"false\"}",
		"{\"aud\":\"our-app\",\"email_verified\":\"true\"}"
	})
	@DisplayName("accounts of other apps and unverified emails are refused")
	void rejectsAccount(String account) {
		codeAccepted(account);
		assertThrows(IllegalArgumentException.class, () -> service.exchange("the-code", "https://waymate.example/cb"));
	}

	@Test
	@DisplayName("a code that Google does not know is refused")
	void rejectsCode() {
		google.expect(requestTo(TOKEN_URL)).andRespond(withBadRequest());
		assertThrows(IllegalArgumentException.class, () -> service.exchange("the-code", "https://waymate.example/cb"));
	}
}
