package com.waymate.service.traffic;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.waymate.service.common.GeoUtils.BoundingBox;
import java.util.List;
import java.util.Map;

/** Road data of one square of the map, independent of the vehicle, as cached in Redis. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MapTile(long fetchedAt, List<Road> roads, List<Point> points) {

	/** @param path flat array: lat, lng, lat, lng, ... in the direction in which the road was drawn */
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Road(long id, Map<String, String> tags, double[] path) {

		/** True when any segment of the road passes through the rectangle (tested by bounding boxes). */
		boolean touches(BoundingBox box) {
			for (int i = 0; i + 3 < path.length; i += 2) {
				if (Math.min(path[i], path[i + 2]) <= box.north() && Math.max(path[i], path[i + 2]) >= box.south()
					&& Math.min(path[i + 1], path[i + 3]) <= box.east() && Math.max(path[i + 1], path[i + 3]) >= box.west()) {
					return true;
				}
			}
			return false;
		}
	}

	/**
	 * @param type     TRAFFIC_SIGNALS, SPEED_CAMERA, STOP, GIVE_WAY, LEVEL_CROSSING, TRAFFIC_SIGN,
	 *                 TRAFFIC_CALMING, HAZARD or TOLL_BOOTH
	 * @param heading  travel direction (degrees) for which the point applies, {@code null} for all
	 * @param speedKmh limit shown on the sign or enforced by the camera, if known
	 * @param code     QCVN 41 sign code, if known
	 * @param label    Vietnamese name of the sign, if known
	 */
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Point(long id, String type, double lat, double lng, Integer heading, Integer speedKmh, String code, String label) {

		boolean isInside(BoundingBox box) {
			return lat >= box.south() && lat <= box.north() && lng >= box.west() && lng <= box.east();
		}
	}
}
