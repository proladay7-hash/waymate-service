package com.waymate.service.traffic;

import com.waymate.service.common.GeoUtils.BoundingBox;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.traffic.MapTile.Point;
import com.waymate.service.traffic.MapTile.Road;
import com.waymate.service.traffic.SpeedLimitPolicy.Direction;
import com.waymate.service.traffic.SpeedLimitPolicy.Rule;
import com.waymate.service.traffic.TrafficReportService.ReportView;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Everything the app needs to warn a rider for the next few kilometres. The app matches the GPS position to
 * a road itself, so warnings keep working with no delay and through short losses of signal.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TrafficAreaService {

	private static final double MIN_RADIUS_KM = 0.5;
	private static final double MAX_RADIUS_KM = 3.0;
	/** Vietnam including its islands. Elsewhere the Vietnamese defaults would be wrong. */
	private static final BoundingBox VIETNAM = new BoundingBox(6.0, 102.0, 23.5, 118.0);

	private final MapTileService tileService;
	private final TrafficReportService reportService;

	/** @param backward rule against the drawing direction; {@code null} when it equals {@code forward} */
	public record RoadView(long id, String name, String kind, boolean oneway, Rule forward, Rule backward, double[] path) {
	}

	/** @param complete false while part of the map data is still loading: ask again in a few seconds */
	public record Area(double lat, double lng, double radiusKm, boolean complete, List<RoadView> roads,
	                   List<Point> points, List<ReportView> reports, String attribution) {
	}

	public Area getArea(UUID userId, double lat, double lng, double radiusKm, VehicleType vehicle) {
		if (!GeoUtils.isValid(lat, lng) || lat < VIETNAM.south() || lat > VIETNAM.north()
			|| lng < VIETNAM.west() || lng > VIETNAM.east()) {
			throw new IllegalArgumentException("Traffic warnings are only available in Vietnam");
		}
		double radius = Math.clamp(radiusKm, MIN_RADIUS_KM, MAX_RADIUS_KM);
		BoundingBox box = GeoUtils.around(lat, lng, radius);
		MapTileService.Tiles tiles = tileService.load(box);

		// A road crossing a tile border is stored in both tiles, so merge by id.
		Map<Long, RoadView> roads = new LinkedHashMap<>();
		Map<Long, Point> points = new LinkedHashMap<>();
		for (MapTile tile : tiles.tiles()) {
			for (Road road : tile.roads()) {
				if (!roads.containsKey(road.id()) && road.touches(box)) {
					roads.put(road.id(), view(road, vehicle));
				}
			}
			for (Point point : tile.points()) {
				if (point.isInside(box)) {
					points.put(point.id(), point);
				}
			}
		}
		return new Area(lat, lng, radius, tiles.complete(), List.copyOf(roads.values()), List.copyOf(points.values()),
			activeReports(box, userId), "© OpenStreetMap contributors (ODbL)");
	}

	private List<ReportView> activeReports(BoundingBox box, UUID userId) {
		try {
			return reportService.findActive(box, userId);
		} catch (Exception e) {
			log.warn("Community reports unavailable: {}", e.getMessage());
			return List.of();
		}
	}

	private static RoadView view(Road road, VehicleType vehicle) {
		Map<String, String> tags = road.tags();
		boolean oneway = SpeedLimitPolicy.isOneway(tags);
		Rule forward = SpeedLimitPolicy.resolve(tags, vehicle, Direction.FORWARD);
		Rule backward = oneway ? forward : SpeedLimitPolicy.resolve(tags, vehicle, Direction.BACKWARD);
		return new RoadView(road.id(), tags.getOrDefault("name", tags.get("ref")), tags.get("highway"), oneway,
			forward, backward.equals(forward) ? null : backward, road.path());
	}
}
