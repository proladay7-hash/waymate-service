package com.waymate.service.traffic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.common.GeoUtils.BoundingBox;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collection;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Reads roads, signs, traffic lights and cameras from OpenStreetMap through the Overpass API. */
@Component
@RequiredArgsConstructor
@Slf4j
public class OverpassClient {

	/** Vietnamese default limits must not be applied to roads across the border. */
	private static final String VIETNAM = "area[\"ISO3166-1\"=\"VN\"][\"admin_level\"=\"2\"]->.vn;";
	private static final String ROADS = "way[\"highway\"~\"^(motorway|trunk|primary|secondary|tertiary)(_link)?$|^(unclassified|residential|living_street)$\"]";
	private static final String[] POINTS = {
		"node[\"highway\"~\"^(traffic_signals|speed_camera|stop|give_way)$\"]",
		"node[\"railway\"=\"level_crossing\"]",
		"node[\"barrier\"=\"toll_booth\"]",
		"node[\"traffic_sign\"]",
		"node[\"traffic_calming\"]",
		"node[\"hazard\"]"
	};

	private final TrafficProperties properties;
	private final ObjectMapper objectMapper;
	private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	/** One request for all areas, which costs the server far less than one request per area. */
	OverpassParser.Result fetch(Collection<BoundingBox> areas) throws IOException, InterruptedException {
		OverpassParser.Result result = OverpassParser.parse(run(query(areas)));
		log.info("Loaded {} roads and {} points for {} tile(s)", result.roads().size(), result.points().size(), areas.size());
		return result;
	}

	/** Runs a query in Overpass QL on the first server that answers. */
	public JsonNode run(String overpassQl) throws IOException, InterruptedException {
		String body = "data=" + URLEncoder.encode(overpassQl, StandardCharsets.UTF_8);
		IOException failure = new IOException("No Overpass server is configured");
		for (String url : properties.getOverpassUrls()) {
			try {
				return send(url, body);
			} catch (IOException e) {
				log.warn("Map data server {} failed: {}", URI.create(url).getHost(), e.toString());
				failure = e;
			}
		}
		throw failure;
	}

	private JsonNode send(String url, String body) throws IOException, InterruptedException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
			.timeout(Duration.ofSeconds(60))
			.header("User-Agent", properties.getUserAgent())
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString(body))
			.build();
		HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
		if (response.statusCode() != 200) {
			throw new IOException("HTTP " + response.statusCode());
		}
		JsonNode root = objectMapper.readTree(response.body());
		// Overpass reports timeouts as HTTP 200 with a remark and incomplete data. Caching that would hide roads.
		String remark = root.path("remark").asText("");
		if (remark.contains("error") || remark.contains("timed out")) {
			throw new IOException("incomplete data: " + remark);
		}
		if (!root.path("elements").isArray()) {
			throw new IOException("answer has no elements");
		}
		return root;
	}

	static String query(Collection<BoundingBox> areas) {
		StringBuilder query = new StringBuilder("[out:json][timeout:50];").append(VIETNAM).append('(');
		for (BoundingBox area : areas) {
			query.append(ROADS).append("(area.vn)").append(filter(area));
		}
		query.append(");out tags geom qt;(");
		for (BoundingBox area : areas) {
			for (String selector : POINTS) {
				query.append(selector).append(filter(area));
			}
		}
		return query.append(");out body qt;").toString();
	}

	private static String filter(BoundingBox box) {
		return String.format(Locale.ROOT, "(%.5f,%.5f,%.5f,%.5f);", box.south(), box.west(), box.north(), box.east());
	}
}
