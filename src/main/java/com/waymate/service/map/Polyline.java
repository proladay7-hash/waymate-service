package com.waymate.service.map;

import java.util.ArrayList;
import java.util.List;

/** Google's encoded polyline format: about 5 bytes per point instead of 20. */
final class Polyline {

	private Polyline() {
	}

	static List<double[]> decode(String encoded, int precision) {
		double factor = Math.pow(10, precision);
		List<double[]> points = new ArrayList<>();
		long lat = 0;
		long lng = 0;
		int[] position = {0};
		while (position[0] < encoded.length()) {
			lat += next(encoded, position);
			lng += next(encoded, position);
			points.add(new double[] {lat / factor, lng / factor});
		}
		return points;
	}

	private static long next(String encoded, int[] position) {
		long result = 0;
		int shift = 0;
		int chunk;
		do {
			if (position[0] >= encoded.length() || shift > 60) {
				throw new IllegalArgumentException("The path is not a valid polyline");
			}
			chunk = encoded.charAt(position[0]++) - 63;
			if (chunk < 0 || chunk > 63) {
				throw new IllegalArgumentException("The path is not a valid polyline");
			}
			result |= (long) (chunk & 0x1f) << shift;
			shift += 5;
		} while (chunk >= 0x20);
		return (result & 1) != 0 ? ~(result >> 1) : result >> 1;
	}

	static String encode(List<double[]> points, int precision) {
		double factor = Math.pow(10, precision);
		StringBuilder text = new StringBuilder();
		long lastLat = 0;
		long lastLng = 0;
		for (double[] point : points) {
			long lat = Math.round(point[0] * factor);
			long lng = Math.round(point[1] * factor);
			append(text, lat - lastLat);
			append(text, lng - lastLng);
			lastLat = lat;
			lastLng = lng;
		}
		return text.toString();
	}

	private static void append(StringBuilder text, long value) {
		long rest = value < 0 ? ~(value << 1) : value << 1;
		while (rest >= 0x20) {
			text.append((char) ((0x20 | (rest & 0x1f)) + 63));
			rest >>= 5;
		}
		text.append((char) (rest + 63));
	}
}
