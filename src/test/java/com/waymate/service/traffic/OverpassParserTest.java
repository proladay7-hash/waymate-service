package com.waymate.service.traffic;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.traffic.MapTile.Point;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class OverpassParserTest {

	private static final String ANSWER = """
		{"elements":[
		 {"type":"way","id":1,"tags":{"highway":"primary","name":"Lê Lợi","surface":"asphalt"},
		  "geometry":[{"lat":10.0,"lon":106.0},{"lat":10.001,"lon":106.0},{"lat":10.002,"lon":106.0}]},
		 {"type":"way","id":2,"tags":{"highway":"secondary","oneway":"-1","maxspeed:forward":"50"},
		  "geometry":[{"lat":11.0,"lon":106.0},{"lat":11.001,"lon":106.0}]},
		 {"type":"node","id":10,"lat":10.001,"lon":106.0,"tags":{"highway":"traffic_signals","traffic_signals:direction":"backward"}},
		 {"type":"node","id":11,"lat":10.0015,"lon":106.0,"tags":{"traffic_sign":"VN:P.127[60]","maxspeed":"60","direction":"S"}},
		 {"type":"node","id":12,"lat":10.0,"lon":106.0,"tags":{"traffic_sign":"yes"}},
		 {"type":"node","id":13,"lat":10.0,"lon":106.0,"tags":{"highway":"speed_camera","maxspeed":"50","direction":"90"}}
		]}""";

	private final OverpassParser.Result result;

	OverpassParserTest() throws Exception {
		result = OverpassParser.parse(new ObjectMapper().readTree(ANSWER));
	}

	private Map<Long, Point> points() {
		return result.points().stream().collect(Collectors.toMap(Point::id, Function.identity()));
	}

	@Test
	@DisplayName("roads keep their geometry and only the tags we use")
	void roads() {
		MapTile.Road road = result.roads().get(0);
		assertEquals(Map.of("highway", "primary", "name", "Lê Lợi"), road.tags());
		assertArrayEquals(new double[] {10.0, 106.0, 10.001, 106.0, 10.002, 106.0}, road.path());
	}

	@Test
	@DisplayName("a road drawn against the traffic is turned around, together with its limits")
	void reversedOneway() {
		MapTile.Road road = result.roads().get(1);
		assertArrayEquals(new double[] {11.001, 106.0, 11.0, 106.0}, road.path());
		assertEquals("50", road.tags().get("maxspeed:backward"));
	}

	@Test
	@DisplayName("directions become the travel heading a point applies to")
	void headings() {
		assertEquals(180, points().get(10L).heading()); // road runs north, signal is for the other way
		assertEquals(0, points().get(11L).heading());   // sign facing south is read by riders going north
		assertNull(points().get(13L).heading());        // cameras warn both ways
	}

	@Test
	@DisplayName("signs are named by code; unknown signs are dropped")
	void signs() {
		assertEquals("P.127", points().get(11L).code());
		assertEquals("Tốc độ tối đa cho phép", points().get(11L).label());
		assertEquals(60, points().get(11L).speedKmh());
		assertNull(points().get(12L));
		assertEquals("Cấm xe ô tô", TrafficSignCatalog.nameOf(TrafficSignCatalog.codeOf("VN:P103b")));
	}
}
