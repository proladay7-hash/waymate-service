package com.waymate.service.map;

import com.fasterxml.jackson.databind.JsonNode;
import com.waymate.service.common.AsyncConfig;
import com.waymate.service.common.GeoUtils.BoundingBox;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.map.MapServerClient.Answer;
import com.waymate.service.traffic.OverpassClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/** Searches places by name and lists petrol stations, hotels and other stops around the rider. */
@Service
@Slf4j
public class PlaceService {

	/** Places are loaded and cached in squares of about 5.5 km. */
	private static final double CELL_DEGREES = 0.05;
	private static final int MAX_CELLS = 20;
	private static final int MAX_PLACES = 250;
	private static final long RETRY_DELAY_MS = 60_000;

	private final MapProperties properties;
	private final MapServerClient client;
	private final OverpassClient overpass;
	private final Executor executor;
	private final Map<Cell, CompletableFuture<Void>> loading = new ConcurrentHashMap<>();
	private final Map<Cell, Long> failedAt = new ConcurrentHashMap<>();

	public PlaceService(MapProperties properties, MapServerClient client, OverpassClient overpass,
	                    @Qualifier(AsyncConfig.TRAFFIC_EXECUTOR) Executor executor) {
		this.properties = properties;
		this.client = client;
		this.overpass = overpass;
		this.executor = executor;
	}

	public enum PlaceType {
		FUEL, HOTEL, FOOD, REPAIR, HOSPITAL, ATM, VIEWPOINT;

		static PlaceType of(JsonNode tags) {
			PlaceType amenity = switch (tags.path("amenity").asText()) {
				case "fuel" -> FUEL;
				case "restaurant", "cafe" -> FOOD;
				case "hospital", "clinic" -> HOSPITAL;
				case "atm" -> ATM;
				default -> null;
			};
			if (amenity != null) {
				return amenity;
			}
			return switch (tags.path("tourism").asText()) {
				case "hotel", "motel", "guest_house", "hostel", "camp_site" -> HOTEL;
				case "viewpoint" -> VIEWPOINT;
				default -> tags.path("shop").asText().matches("motorcycle|motorcycle_repair|car_repair") ? REPAIR : null;
			};
		}
	}

	/** @param type null for a search result that is none of the listed kinds */
	public record Place(String id, PlaceType type, String name, String address, double lat, double lng, String phone, String openingHours) {
	}

	/** @param complete false while part of the area is still loading: ask again in a few seconds */
	public record Places(List<Place> places, boolean complete, String attribution) {
	}

	private record Cell(int y, int x) {

		BoundingBox bounds() {
			return new BoundingBox(y * CELL_DEGREES, x * CELL_DEGREES, (y + 1) * CELL_DEGREES, (x + 1) * CELL_DEGREES);
		}

		String key() {
			return "map:places:v1:" + y + ":" + x;
		}
	}

	/** @param lat position of the rider or of the map, so that nearby places come first; may be null */
	public List<Place> search(String text, Double lat, Double lng) {
		String query = text == null ? "" : text.trim();
		if (query.length() < 2 || query.length() > 120) {
			return List.of();
		}
		StringBuilder url = new StringBuilder(properties.getSearchUrl()).append("/api/?limit=10")
			.append("&bbox=102,6,118,23.5")
			.append("&q=").append(URLEncoder.encode(query, StandardCharsets.UTF_8));
		if (GeoUtils.isValid(lat, lng)) {
			// About 1 km: precise enough to sort by distance, and it does not give away where the rider lives.
			url.append(String.format(Locale.ROOT, "&lat=%.2f&lon=%.2f", lat, lng));
		}
		Answer answer = client.get(url.toString());
		List<Place> places = new ArrayList<>();
		for (JsonNode feature : answer.body().path("features")) {
			Place place = searchResult(feature);
			if (place != null) {
				places.add(place);
			}
		}
		return places;
	}

	private static Place searchResult(JsonNode feature) {
		JsonNode info = feature.path("properties");
		String street = Stream.of(info.path("housenumber").asText(null), info.path("street").asText(null))
			.filter(Objects::nonNull).collect(Collectors.joining(" "));
		String name = info.path("name").asText(street);
		if (name.isBlank()) {
			return null;
		}
		Set<String> address = new LinkedHashSet<>();
		Stream.of(street, info.path("district").asText(""), info.path("city").asText(""), info.path("state").asText(""),
			info.path("country").asText("")).filter(part -> !part.isBlank() && !part.equals(name)).forEach(address::add);
		return new Place(info.path("osm_type").asText().toLowerCase() + info.path("osm_id").asText(), null, name,
			String.join(", ", address), feature.path("geometry").path("coordinates").path(1).asDouble(),
			feature.path("geometry").path("coordinates").path(0).asDouble(), null, null);
	}

	public Places inArea(BoundingBox area, Collection<PlaceType> types) {
		if (!GeoUtils.isValid(area.south(), area.west()) || !GeoUtils.isValid(area.north(), area.east())
			|| area.south() >= area.north() || area.west() >= area.east()) {
			throw new IllegalArgumentException("The area is not valid");
		}
		List<Cell> cells = cells(area);
		if (cells.size() > MAX_CELLS) {
			throw new IllegalArgumentException("Zoom in to see places");
		}
		Map<Cell, Place[]> found = readAll(cells);
		List<Cell> missing = cells.stream().filter(cell -> !found.containsKey(cell)).toList();
		if (!missing.isEmpty()) {
			waitFor(missing.stream().map(this::load).toList());
			found.putAll(readAll(missing));
		}
		double centerLat = (area.south() + area.north()) / 2;
		double centerLng = (area.west() + area.east()) / 2;
		List<Place> places = found.values().stream().flatMap(Stream::of)
			.filter(place -> types.contains(place.type()) && place.lat() >= area.south() && place.lat() <= area.north()
				&& place.lng() >= area.west() && place.lng() <= area.east())
			.sorted(Comparator.comparingDouble(place -> GeoUtils.distanceKm(centerLat, centerLng, place.lat(), place.lng())))
			.limit(MAX_PLACES)
			.toList();
		return new Places(places, found.size() == cells.size(), "© OpenStreetMap contributors (ODbL)");
	}

	private static List<Cell> cells(BoundingBox area) {
		List<Cell> cells = new ArrayList<>();
		for (int y = (int) Math.floor(area.south() / CELL_DEGREES); y <= Math.floor(area.north() / CELL_DEGREES); y++) {
			for (int x = (int) Math.floor(area.west() / CELL_DEGREES); x <= Math.floor(area.east() / CELL_DEGREES); x++) {
				cells.add(new Cell(y, x));
				if (cells.size() > MAX_CELLS) {
					return cells;
				}
			}
		}
		return cells;
	}

	private Map<Cell, Place[]> readAll(List<Cell> cells) {
		Map<Cell, Place[]> found = new HashMap<>();
		cells.forEach(cell -> client.readCache(cell.key(), Place[].class).ifPresent(places -> found.put(cell, places)));
		return found;
	}

	private CompletableFuture<Void> load(Cell cell) {
		Long failure = failedAt.get(cell);
		if (failure != null && System.currentTimeMillis() - failure < RETRY_DELAY_MS) {
			return CompletableFuture.completedFuture(null);
		}
		CompletableFuture<Void> own = new CompletableFuture<>();
		CompletableFuture<Void> other = loading.putIfAbsent(cell, own);
		if (other != null) {
			return other;
		}
		executor.execute(() -> {
			try {
				client.writeCache(cell.key(), parse(overpass.run(query(cell.bounds()))), properties.getKeepPlacesFor());
				failedAt.remove(cell);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (Exception e) {
				failedAt.put(cell, System.currentTimeMillis());
				log.warn("Could not load places of {}: {}", cell, e.toString());
			} finally {
				loading.remove(cell, own);
				own.complete(null);
			}
		});
		return own;
	}

	private void waitFor(List<CompletableFuture<Void>> futures) {
		try {
			CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
				.get(properties.getMaxWait().toMillis(), TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			log.debug("Places are still loading");
		}
	}

	static String query(BoundingBox box) {
		String filter = String.format(Locale.ROOT, "(%.5f,%.5f,%.5f,%.5f);", box.south(), box.west(), box.north(), box.east());
		return "[out:json][timeout:50];("
			+ "nwr[\"amenity\"~\"^(fuel|restaurant|cafe|hospital|clinic|atm)$\"]" + filter
			+ "nwr[\"tourism\"~\"^(hotel|motel|guest_house|hostel|camp_site|viewpoint)$\"]" + filter
			+ "nwr[\"shop\"~\"^(motorcycle|motorcycle_repair|car_repair)$\"]" + filter
			+ ");out tags center qt;";
	}

	static List<Place> parse(JsonNode root) {
		List<Place> places = new ArrayList<>();
		for (JsonNode element : root.path("elements")) {
			JsonNode tags = element.path("tags");
			PlaceType type = PlaceType.of(tags);
			JsonNode position = element.has("center") ? element.path("center") : element;
			if (type == null || !position.has("lat")) {
				continue;
			}
			String name = Stream.of("name", "brand", "operator").map(key -> tags.path(key).asText(""))
				.filter(value -> !value.isBlank()).findFirst().orElse(null);
			// A restaurant without a name helps nobody, a petrol station does.
			if (name == null && (type == PlaceType.FOOD || type == PlaceType.HOTEL)) {
				continue;
			}
			String address = Stream.of("addr:housenumber", "addr:street", "addr:district", "addr:city").map(key -> tags.path(key).asText(""))
				.filter(value -> !value.isBlank()).collect(Collectors.joining(" "));
			places.add(new Place(element.path("type").asText().charAt(0) + element.path("id").asText(), type, name,
				address.isBlank() ? null : address, position.path("lat").asDouble(), position.path("lon").asDouble(),
				tags.path("phone").asText(tags.path("contact:phone").asText(null)), tags.path("opening_hours").asText(null)));
		}
		return places;
	}
}
