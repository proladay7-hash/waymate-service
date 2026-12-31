package com.waymate.service.traffic;

import com.fasterxml.jackson.databind.JsonNode;
import com.waymate.service.traffic.MapTile.Point;
import com.waymate.service.traffic.MapTile.Road;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Turns an Overpass API answer into roads and warning points. */
final class OverpassParser {

	/** Only tags that influence the warnings are kept; everything else would just fill the cache. */
	private static final List<String> ROAD_TAGS = List.of(
		"highway", "name", "ref", "oneway", "lanes", "junction", "motorroad", "motor_vehicle", "motorcar", "motorcycle", "moped",
		"maxspeed", "maxspeed:forward", "maxspeed:backward", "maxspeed:type", "source:maxspeed", "zone:traffic",
		"maxspeed:motorcycle", "maxspeed:motorcycle:forward", "maxspeed:motorcycle:backward",
		"maxspeed:moped", "maxspeed:moped:forward", "maxspeed:moped:backward",
		"maxspeed:motorcar", "maxspeed:motorcar:forward", "maxspeed:motorcar:backward");

	private static final List<String> COMPASS = List.of(
		"N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW");

	record Result(List<Road> roads, List<Point> points) {
	}

	private OverpassParser() {
	}

	static Result parse(JsonNode root) {
		JsonNode elements = root.path("elements");
		if (!elements.isArray()) {
			throw new IllegalArgumentException("Overpass answer has no elements");
		}
		List<Road> roads = new ArrayList<>();
		// Travel bearing at each vertex, needed for nodes whose direction is given relative to the road.
		// A vertex shared by several roads is ambiguous and is stored as NaN.
		Map<String, Double> bearings = new HashMap<>();
		for (JsonNode element : elements) {
			if ("way".equals(element.path("type").asText())) {
				Road road = road(element);
				if (road != null) {
					roads.add(road);
					indexBearings(road, bearings);
				}
			}
		}
		List<Point> points = new ArrayList<>();
		for (JsonNode element : elements) {
			if ("node".equals(element.path("type").asText())) {
				Point point = point(element, bearings);
				if (point != null) {
					points.add(point);
				}
			}
		}
		return new Result(roads, points);
	}

	private static Road road(JsonNode way) {
		JsonNode geometry = way.path("geometry");
		if (geometry.size() < 2) {
			return null;
		}
		double[] path = new double[geometry.size() * 2];
		for (int i = 0; i < geometry.size(); i++) {
			path[i * 2] = round(geometry.get(i).path("lat").asDouble());
			path[i * 2 + 1] = round(geometry.get(i).path("lon").asDouble());
		}
		Map<String, String> tags = new HashMap<>();
		for (String key : ROAD_TAGS) {
			String value = tag(way, key);
			if (value != null) {
				tags.put(key, value);
			}
		}
		if ("-1".equals(tags.get("oneway"))) {
			// Drawn against the traffic: turn it around so that "forward" always means the travel direction.
			reverse(path);
			tags.put("oneway", "yes");
			swap(tags, "maxspeed:forward", "maxspeed:backward");
		}
		return new Road(way.path("id").asLong(), tags, path);
	}

	private static Point point(JsonNode node, Map<String, Double> bearings) {
		String type = typeOf(node);
		if (type == null) {
			return null;
		}
		double lat = round(node.path("lat").asDouble());
		double lng = round(node.path("lon").asDouble());
		String sign = tag(node, "traffic_sign");
		String code = "TRAFFIC_SIGN".equals(type) ? TrafficSignCatalog.codeOf(sign) : null;
		String label = TrafficSignCatalog.nameOf(code);
		Integer speed = SpeedLimitPolicy.parseSpeed(tag(node, "maxspeed"));
		if (code == null && "TRAFFIC_SIGN".equals(type)) {
			if ("maxspeed".equals(sign)) {
				code = "P.127";
				label = TrafficSignCatalog.nameOf(code);
			} else if ("city_limit".equals(sign)) {
				label = "Bắt đầu hoặc hết khu đông dân cư";
			} else {
				return null; // A sign we cannot name would only distract the driver.
			}
		}
		// Mappers disagree on what the direction of a camera means, so cameras warn in both directions.
		Integer heading = "SPEED_CAMERA".equals(type) ? null : headingOf(node, bearings.get(key(lat, lng)));
		return new Point(node.path("id").asLong(), type, lat, lng, heading, speed, code, label);
	}

	private static String typeOf(JsonNode node) {
		String highway = tag(node, "highway");
		if (highway != null) {
			switch (highway) {
				case "traffic_signals": return "TRAFFIC_SIGNALS";
				case "speed_camera": return "SPEED_CAMERA";
				case "stop": return "STOP";
				case "give_way": return "GIVE_WAY";
				default: break;
			}
		}
		if ("level_crossing".equals(tag(node, "railway"))) {
			return "LEVEL_CROSSING";
		}
		if ("toll_booth".equals(tag(node, "barrier"))) {
			return "TOLL_BOOTH";
		}
		if (tag(node, "hazard") != null) {
			return "HAZARD";
		}
		String calming = tag(node, "traffic_calming");
		if (calming != null && !"no".equals(calming)) {
			return "TRAFFIC_CALMING";
		}
		return tag(node, "traffic_sign") != null ? "TRAFFIC_SIGN" : null;
	}

	private static Integer headingOf(JsonNode node, Double roadBearing) {
		String direction = tag(node, "traffic_signals:direction");
		if (direction == null) {
			direction = tag(node, "direction");
		}
		if (direction == null) {
			return null;
		}
		if ("forward".equals(direction) || "backward".equals(direction)) {
			if (roadBearing == null || roadBearing.isNaN()) {
				return null;
			}
			return (int) Math.round("forward".equals(direction) ? roadBearing : roadBearing + 180) % 360;
		}
		// An absolute direction tells where the sign faces, which is towards the oncoming driver.
		int compass = COMPASS.indexOf(direction.toUpperCase(Locale.ROOT));
		if (compass >= 0) {
			return (int) Math.round(compass * 22.5 + 180) % 360;
		}
		try {
			return (int) Math.floorMod(Math.round(Double.parseDouble(direction)) + 180, 360L);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static void indexBearings(Road road, Map<String, Double> bearings) {
		double[] path = road.path();
		int vertices = path.length / 2;
		for (int i = 0; i < vertices; i++) {
			int from = Math.max(0, i - 1);
			int to = Math.min(vertices - 1, i + 1);
			double bearing = bearing(path[from * 2], path[from * 2 + 1], path[to * 2], path[to * 2 + 1]);
			bearings.merge(key(path[i * 2], path[i * 2 + 1]), bearing, (a, b) -> Double.NaN);
		}
	}

	static double bearing(double lat1, double lng1, double lat2, double lng2) {
		double dLng = Math.toRadians(lng2 - lng1);
		double y = Math.sin(dLng) * Math.cos(Math.toRadians(lat2));
		double x = Math.cos(Math.toRadians(lat1)) * Math.sin(Math.toRadians(lat2))
			- Math.sin(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.cos(dLng);
		return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
	}

	private static void reverse(double[] path) {
		for (int i = 0, j = path.length - 2; i < j; i += 2, j -= 2) {
			double lat = path[i];
			double lng = path[i + 1];
			path[i] = path[j];
			path[i + 1] = path[j + 1];
			path[j] = lat;
			path[j + 1] = lng;
		}
	}

	private static void swap(Map<String, String> tags, String a, String b) {
		String valueA = tags.remove(a);
		String valueB = tags.remove(b);
		if (valueA != null) {
			tags.put(b, valueA);
		}
		if (valueB != null) {
			tags.put(a, valueB);
		}
	}

	private static String tag(JsonNode element, String key) {
		JsonNode value = element.path("tags").get(key);
		return value != null && !value.asText().isBlank() ? value.asText() : null;
	}

	private static String key(double lat, double lng) {
		return lat + "," + lng;
	}

	/** Six decimals are about 10 cm, far finer than a phone's GPS. */
	private static double round(double value) {
		return Math.round(value * 1e6) / 1e6;
	}
}
