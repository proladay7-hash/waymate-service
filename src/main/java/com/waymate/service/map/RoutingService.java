package com.waymate.service.map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.map.MapServerClient.Answer;
import com.waymate.service.traffic.VehicleType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Plans routes with turn instructions through a Valhalla server. */
@Service
@RequiredArgsConstructor
public class RoutingService {

	static final int MAX_POINTS = 25;
	private static final int SHAPE_PRECISION = 6;
	private static final int PATH_PRECISION = 5;
	/** Longest scooter route that public Valhalla servers accept. */
	private static final double MAX_MOPED_KM = 150;
	private static final int NO_ROUTE = 442;

	private final MapProperties properties;
	private final MapServerClient client;
	private final ObjectMapper objectMapper;

	/** @param stop true when the rider wants to arrive here, false to only pass by */
	public record Point(double lat, double lng, boolean stop) {
	}

	public record RouteRequest(List<Point> points, VehicleType vehicle, String language) {
	}

	/**
	 * @param type      kind of turn, for the arrow
	 * @param pathIndex position in the path, counted in points
	 */
	public record Step(Turn type, String instruction, String street, double distanceMeters, double durationSeconds,
	                   int pathIndex, int roundaboutExit) {
	}

	/** @param path encoded polyline with precision 5 */
	public record Route(double distanceMeters, double durationSeconds, boolean toll, boolean ferry, String path, List<Step> steps) {
	}

	public record Routes(List<Route> routes, String attribution) {
	}

	public enum Turn {
		START, STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, U_TURN, ROUNDABOUT, MERGE, FERRY, ARRIVE;

		/** @param type maneuver number of Valhalla */
		static Turn of(int type) {
			return switch (type) {
				case 1, 2, 3 -> START;
				case 4, 5, 6 -> ARRIVE;
				case 9, 18, 20, 23, 37 -> SLIGHT_RIGHT;
				case 10 -> RIGHT;
				case 11 -> SHARP_RIGHT;
				case 12, 13 -> U_TURN;
				case 14 -> SHARP_LEFT;
				case 15 -> LEFT;
				case 16, 19, 21, 24, 38 -> SLIGHT_LEFT;
				case 25 -> MERGE;
				case 26, 27 -> ROUNDABOUT;
				case 28, 29 -> FERRY;
				default -> STRAIGHT;
			};
		}
	}

	public Routes plan(RouteRequest request) {
		List<Point> points = request.points() != null ? request.points() : List.of();
		if (points.size() < 2 || points.size() > MAX_POINTS) {
			throw new IllegalArgumentException("A route needs 2 to " + MAX_POINTS + " points");
		}
		if (points.stream().anyMatch(p -> p == null || !GeoUtils.isValid(p.lat(), p.lng()))) {
			throw new IllegalArgumentException("The route contains an invalid position");
		}
		ObjectNode body = body(points, request.vehicle(), "en".equalsIgnoreCase(request.language()) ? "en-US" : "vi-VN");
		String key = "map:route:v1:" + UUID.nameUUIDFromBytes(body.toString().getBytes(StandardCharsets.UTF_8));
		return client.readCache(key, Routes.class).orElseGet(() -> {
			Routes routes = parse(client.post(properties.getRoutingUrl() + "/route", body));
			client.writeCache(key, routes, properties.getKeepRoutesFor());
			return routes;
		});
	}

	private ObjectNode body(List<Point> points, VehicleType vehicle, String language) {
		ObjectNode body = objectMapper.createObjectNode();
		ArrayNode locations = body.putArray("locations");
		for (int i = 0; i < points.size(); i++) {
			boolean end = i == 0 || i == points.size() - 1;
			locations.addObject()
				// About 1 m. More digits would only make equal requests look different.
				.put("lat", Math.round(points.get(i).lat() * 1e5) / 1e5)
				.put("lon", Math.round(points.get(i).lng() * 1e5) / 1e5)
				.put("type", end || points.get(i).stop() ? "break" : "through");
		}
		String costing = costing(points, vehicle);
		body.put("costing", costing);
		if (!costing.equals("auto")) {
			// Motorcycles and mopeds are not allowed on Vietnamese expressways.
			body.putObject("costing_options").putObject(costing).put("use_highways", 0);
		}
		body.putObject("directions_options").put("language", language).put("units", "kilometers");
		if (points.size() == 2) {
			body.put("alternates", 2);
		}
		return body;
	}

	private static String costing(List<Point> points, VehicleType vehicle) {
		if (vehicle == VehicleType.CAR) {
			return "auto";
		}
		double km = 0;
		for (int i = 1; i < points.size(); i++) {
			km += GeoUtils.distanceKm(points.get(i - 1).lat(), points.get(i - 1).lng(), points.get(i).lat(), points.get(i).lng());
		}
		return vehicle == VehicleType.MOPED && km < MAX_MOPED_KM ? "motor_scooter" : "motorcycle";
	}

	private static Routes parse(Answer answer) {
		if (answer.status() != 200) {
			throw new IllegalArgumentException(answer.body().path("error_code").asInt() == NO_ROUTE
				? "There is no road between these places."
				: "No route was found between these places.");
		}
		List<Route> routes = new ArrayList<>();
		routes.add(route(answer.body().path("trip")));
		answer.body().path("alternates").forEach(alternate -> routes.add(route(alternate.path("trip"))));
		return new Routes(routes, "© OpenStreetMap contributors, Valhalla");
	}

	private static Route route(JsonNode trip) {
		List<double[]> path = new ArrayList<>();
		List<Step> steps = new ArrayList<>();
		for (JsonNode leg : trip.path("legs")) {
			// The last point of a leg is the first point of the next one.
			int offset = Math.max(0, path.size() - 1);
			List<double[]> shape = Polyline.decode(leg.path("shape").asText(), SHAPE_PRECISION);
			path.addAll(path.isEmpty() ? shape : shape.subList(1, shape.size()));
			for (JsonNode maneuver : leg.path("maneuvers")) {
				steps.add(step(maneuver, offset));
			}
		}
		JsonNode summary = trip.path("summary");
		return new Route(summary.path("length").asDouble() * 1000, summary.path("time").asDouble(),
			summary.path("has_toll").asBoolean(), summary.path("has_ferry").asBoolean(),
			Polyline.encode(path, PATH_PRECISION), steps);
	}

	private static Step step(JsonNode maneuver, int offset) {
		List<String> streets = StreamSupport.stream(maneuver.path("street_names").spliterator(), false).map(JsonNode::asText).toList();
		String instruction = maneuver.path("instruction").asText();
		if (streets.size() > 1) {
			// OpenStreetMap often has a street twice, as "Lê Lai" and as "Đường Lê Lai".
			instruction = instruction.replace(String.join("/", streets), streets.getFirst());
		}
		return new Step(Turn.of(maneuver.path("type").asInt()), instruction, streets.isEmpty() ? null : streets.getFirst(),
			maneuver.path("length").asDouble() * 1000, maneuver.path("time").asDouble(),
			offset + maneuver.path("begin_shape_index").asInt(), maneuver.path("roundabout_exit_count").asInt(0));
	}
}
