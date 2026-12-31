package com.waymate.service.common;

/** Small geographic helpers shared by SOS dispatch and traffic alerts. */
public final class GeoUtils {

	private static final double EARTH_RADIUS_KM = 6371.0;
	/** Length of one degree of latitude. */
	private static final double KM_PER_DEGREE = 111.32;

	private GeoUtils() {
	}

	/** Latitude/longitude rectangle. */
	public record BoundingBox(double south, double west, double north, double east) {
	}

	/** Great-circle (Haversine) distance in kilometres. */
	public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
		double dLat = Math.toRadians(lat2 - lat1);
		double dLon = Math.toRadians(lon2 - lon1);
		double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
			+ Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
		return EARTH_RADIUS_KM * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
	}

	/** Rectangle that fully contains the circle; use it as a cheap indexed pre-filter. */
	public static BoundingBox around(double lat, double lng, double radiusKm) {
		double dLat = radiusKm / KM_PER_DEGREE;
		double dLng = radiusKm / (KM_PER_DEGREE * Math.max(0.01, Math.cos(Math.toRadians(lat))));
		return new BoundingBox(lat - dLat, lng - dLng, lat + dLat, lng + dLng);
	}

	public static boolean isValid(Double lat, Double lng) {
		return lat != null && lng != null && Double.isFinite(lat) && Double.isFinite(lng)
			&& Math.abs(lat) <= 90 && Math.abs(lng) <= 180;
	}
}
