package com.waymate.service.traffic;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code waymate.traffic}. */
@Data
@ConfigurationProperties(prefix = "waymate.traffic")
public class TrafficProperties {

	/**
	 * Overpass API endpoints, tried in order until one answers. Public servers are run by volunteers and are
	 * fine for development; host your own with a Vietnam extract before selling the feature.
	 */
	private List<String> overpassUrls = new ArrayList<>(List.of(
		"https://overpass.private.coffee/api/interpreter",
		"https://maps.vk.com/osm/tools/overpass/api/interpreter"
	));

	/** Overpass operators ask automated clients to identify themselves. */
	private String userAgent = "traffic-alert-service/1.0";

	/** Data older than this is still served, while a fresh copy is fetched in the background. */
	private Duration refreshAfter = Duration.ofDays(7);

	/** Data older than this is dropped from Redis. */
	private Duration keepFor = Duration.ofDays(60);

	/** How long a request waits for map data that is not cached yet. */
	private Duration maxWait = Duration.ofSeconds(8);
}
