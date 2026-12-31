package com.waymate.service.identity;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code waymate.oauth2.google}. */
@Data
@ConfigurationProperties(prefix = "waymate.oauth2.google")
public class GoogleProperties {

	private String clientId = "";
	private String clientSecret = "";

	/** Public HTTPS address of this server's callback, registered in the Google Cloud console. */
	private String redirectUri = "";

	/** Expo proxy address registered in the Google Cloud console. For development only, used without a redirect address. */
	private String expoProxy = "";

	public boolean usesProxy() {
		return redirectUri.isBlank();
	}

	public boolean isConfigured() {
		return !clientId.isBlank() && !clientSecret.isBlank() && !(redirectUri.isBlank() && expoProxy.isBlank());
	}
}
