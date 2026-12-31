package com.waymate.service.map;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings under {@code waymate.map}. The default servers are run by volunteers and are fine for development;
 * host your own with a Vietnam extract for production.
 */
@Data
@ConfigurationProperties(prefix = "waymate.map")
public class MapProperties {

	/** Valhalla routing server. */
	private String routingUrl = "https://valhalla1.openstreetmap.de";

	/** Photon search server. */
	private String searchUrl = "https://photon.komoot.io";

	private Duration timeout = Duration.ofSeconds(20);
	private Duration keepRoutesFor = Duration.ofHours(12);
	private Duration keepPlacesFor = Duration.ofDays(14);

	/** How long a request waits for places that are not cached yet. */
	private Duration maxWait = Duration.ofSeconds(9);
}
