package com.waymate.service.traffic;

import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Works out the speed limit of a road for a vehicle in Vietnam.
 *
 * <p>Order of precedence, following Thông tư 38/2024/TT-BGTVT (in force since 2025-01-01):
 * <ol>
 *   <li>the limit on a sign (OpenStreetMap {@code maxspeed}) always wins (article 4);</li>
 *   <li>without a sign the default of the vehicle class applies: article 6 table 1 inside built-up areas,
 *       table 2 outside, article 7 for mopeds.</li>
 * </ol>
 *
 * <p>Map data rarely says whether a road lies in a built-up area ("khu đông dân cư"). An unsigned road
 * therefore gets two numbers: {@code limit}, the lower default that is safe to follow, and
 * {@code certainLimit}, above which the driver is speeding whichever case applies. The app shows the first
 * as an estimate and only raises a spoken alarm above the second.
 */
public final class SpeedLimitPolicy {

	private static final int MOPED_LIMIT = 40;
	private static final int EXPRESSWAY_LIMIT = 120;
	private static final double KM_PER_MILE = 1.609344;
	private static final Pattern NUMERIC = Pattern.compile("^(\\d{1,3})\\s*(km/h|kmh|kph|mph)?$");
	private static final Set<String> TOWN_STREETS = Set.of("residential", "living_street");
	private static final Set<String> FORBIDDEN = Set.of("no", "private");

	/** The two directions of a road can have different signs. */
	public enum Direction { FORWARD, BACKWARD }

	/**
	 * @param limit        limit to display in km/h, or {@code null} when nothing is known
	 * @param certainLimit speed above which the driver is certainly speeding
	 * @param signed       true when the limit comes from a sign, false when it is a legal default
	 * @param prohibited   true when this vehicle may not use the road at all
	 */
	public record Rule(Integer limit, Integer certainLimit, boolean signed, boolean prohibited) {
	}

	private SpeedLimitPolicy() {
	}

	public static Rule resolve(Map<String, String> tags, VehicleType vehicle, Direction direction) {
		String highway = tags.getOrDefault("highway", "");
		boolean prohibited = isProhibited(tags, highway, vehicle);
		Integer signed = signedLimit(tags, vehicle, direction);

		if (vehicle == VehicleType.MOPED) {
			// Article 7 caps mopeds at 40 km/h on every road; a sign can only lower it.
			int limit = signed != null ? Math.min(signed, MOPED_LIMIT) : MOPED_LIMIT;
			return new Rule(limit, limit, signed != null && signed <= MOPED_LIMIT, prohibited);
		}
		if (signed != null) {
			return new Rule(signed, signed, true, prohibited);
		}
		if (highway.startsWith("motorway")) {
			// Expressway limits are always signed and vary between 60 and 120, so do not guess the lower one.
			return new Rule(null, EXPRESSWAY_LIMIT, false, prohibited);
		}
		return defaultRule(tags, highway, vehicle, prohibited);
	}

	private static Rule defaultRule(Map<String, String> tags, String highway, VehicleType vehicle, boolean prohibited) {
		boolean oneway = isOneway(tags);
		Integer lanes = parseInt(tags.get("lanes"));
		// "Đường đôi" or one-way with two or more lanes. A dual carriageway is mapped as two one-way roads.
		boolean wide = oneway && lanes != null && lanes >= 2;
		boolean maybeWide = wide || (oneway && lanes == null);

		int townLow = wide ? 60 : 50;
		int townHigh = maybeWide ? 60 : 50;
		int ruralLow = vehicle == VehicleType.CAR ? (wide ? 90 : 80) : (wide ? 70 : 60);
		int ruralHigh = vehicle == VehicleType.CAR ? (maybeWide ? 90 : 80) : (maybeWide ? 70 : 60);

		String zone = zoneOf(tags);
		if ("urban".equals(zone) || TOWN_STREETS.contains(highway)) {
			return new Rule(townLow, townHigh, false, prohibited);
		}
		if ("rural".equals(zone)) {
			return new Rule(ruralLow, ruralHigh, false, prohibited);
		}
		return new Rule(townLow, ruralHigh, false, prohibited);
	}

	private static Integer signedLimit(Map<String, String> tags, VehicleType vehicle, Direction direction) {
		String suffix = direction == Direction.BACKWARD ? ":backward" : ":forward";
		String vehicleKey = switch (vehicle) {
			case MOTORCYCLE -> "maxspeed:motorcycle";
			case MOPED -> "maxspeed:moped";
			case CAR -> "maxspeed:motorcar";
		};
		for (String key : new String[] {vehicleKey + suffix, vehicleKey, "maxspeed" + suffix, "maxspeed"}) {
			Integer limit = parseSpeed(tags.get(key));
			if (limit != null) {
				return limit;
			}
		}
		return null;
	}

	/** Reads "50", "50 km/h" or "30 mph". Anything else, such as "signals" or "50;80", is not a usable limit. */
	static Integer parseSpeed(String value) {
		if (value == null) {
			return null;
		}
		Matcher matcher = NUMERIC.matcher(value.trim().toLowerCase());
		if (!matcher.matches()) {
			return null;
		}
		int number = Integer.parseInt(matcher.group(1));
		int kmh = "mph".equals(matcher.group(2)) ? (int) Math.round(number * KM_PER_MILE) : number;
		return kmh >= 5 && kmh <= 150 ? kmh : null;
	}

	private static boolean isProhibited(Map<String, String> tags, String highway, VehicleType vehicle) {
		if (vehicle == VehicleType.CAR) {
			return isForbidden(tags, "motorcar", "motor_vehicle");
		}
		String own = vehicle == VehicleType.MOTORCYCLE ? "motorcycle" : "moped";
		String access = tags.get(own);
		if (access != null) {
			return FORBIDDEN.contains(access);
		}
		// Two-wheelers may not use expressways unless signs say otherwise.
		return highway.startsWith("motorway") || "yes".equals(tags.get("motorroad"))
			|| isForbidden(tags, "motor_vehicle");
	}

	private static boolean isForbidden(Map<String, String> tags, String... keys) {
		for (String key : keys) {
			String value = tags.get(key);
			if (value != null) {
				return FORBIDDEN.contains(value);
			}
		}
		return false;
	}

	/** Some mappers record the zone instead of a number, for example {@code maxspeed=VN:urban}. */
	private static String zoneOf(Map<String, String> tags) {
		for (String key : new String[] {"maxspeed", "maxspeed:type", "source:maxspeed", "zone:traffic"}) {
			String value = tags.get(key);
			if ("VN:urban".equalsIgnoreCase(value)) {
				return "urban";
			}
			if ("VN:rural".equalsIgnoreCase(value)) {
				return "rural";
			}
		}
		return null;
	}

	static boolean isOneway(Map<String, String> tags) {
		String oneway = tags.get("oneway");
		if (oneway == null) {
			return tags.getOrDefault("highway", "").equals("motorway") || "roundabout".equals(tags.get("junction"));
		}
		return "yes".equals(oneway) || "1".equals(oneway) || "true".equals(oneway) || "-1".equals(oneway);
	}

	private static Integer parseInt(String value) {
		try {
			return value != null ? Integer.valueOf(value.trim()) : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
