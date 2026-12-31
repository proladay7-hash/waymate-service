package com.waymate.service.traffic;

import com.waymate.service.traffic.SpeedLimitPolicy.Direction;
import com.waymate.service.traffic.SpeedLimitPolicy.Rule;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpeedLimitPolicyTest {

	private static Rule rule(VehicleType vehicle, Map<String, String> tags) {
		return SpeedLimitPolicy.resolve(tags, vehicle, Direction.FORWARD);
	}

	@Test
	@DisplayName("a signed limit wins over every default")
	void signedLimit() {
		Rule rule = rule(VehicleType.MOTORCYCLE, Map.of("highway", "primary", "maxspeed", "80"));
		assertEquals(new Rule(80, 80, true, false), rule);
	}

	@Test
	@DisplayName("each direction uses its own sign")
	void directionalLimits() {
		Map<String, String> tags = Map.of("highway", "primary", "maxspeed:forward", "60", "maxspeed:backward", "40");
		assertEquals(60, SpeedLimitPolicy.resolve(tags, VehicleType.CAR, Direction.FORWARD).limit());
		assertEquals(40, SpeedLimitPolicy.resolve(tags, VehicleType.CAR, Direction.BACKWARD).limit());
	}

	@Test
	@DisplayName("unsigned two-way road: 50 in town, up to 60 (motorcycle) or 80 (car) outside")
	void unsignedTwoWay() {
		Map<String, String> tags = Map.of("highway", "secondary");
		assertEquals(new Rule(50, 60, false, false), rule(VehicleType.MOTORCYCLE, tags));
		assertEquals(new Rule(50, 80, false, false), rule(VehicleType.CAR, tags));
	}

	@Test
	@DisplayName("unsigned dual carriageway: 60 in town, up to 70 (motorcycle) or 90 (car) outside")
	void unsignedDualCarriageway() {
		Map<String, String> tags = Map.of("highway", "trunk", "oneway", "yes", "lanes", "3");
		assertEquals(new Rule(60, 70, false, false), rule(VehicleType.MOTORCYCLE, tags));
		assertEquals(new Rule(60, 90, false, false), rule(VehicleType.CAR, tags));
	}

	@Test
	@DisplayName("a one-way road with unknown lanes stays cautious but does not cry wolf")
	void onewayWithUnknownLanes() {
		assertEquals(new Rule(50, 70, false, false), rule(VehicleType.MOTORCYCLE, Map.of("highway", "primary", "oneway", "yes")));
	}

	@Test
	@DisplayName("residential streets are always built-up")
	void residential() {
		assertEquals(new Rule(50, 50, false, false), rule(VehicleType.CAR, Map.of("highway", "residential")));
	}

	@Test
	@DisplayName("mopeds never exceed 40, but a lower sign applies")
	void moped() {
		assertEquals(new Rule(40, 40, false, false), rule(VehicleType.MOPED, Map.of("highway", "primary", "maxspeed", "80")));
		assertEquals(new Rule(30, 30, true, false), rule(VehicleType.MOPED, Map.of("highway", "primary", "maxspeed", "30")));
	}

	@Test
	@DisplayName("two-wheelers are warned on expressways, cars are not")
	void expressway() {
		Map<String, String> tags = Map.of("highway", "motorway");
		assertTrue(rule(VehicleType.MOTORCYCLE, tags).prohibited());
		assertFalse(rule(VehicleType.CAR, tags).prohibited());
		assertNull(rule(VehicleType.CAR, tags).limit());
		assertEquals(120, rule(VehicleType.CAR, tags).certainLimit());
		assertTrue(rule(VehicleType.MOTORCYCLE, Map.of("highway", "trunk", "motorcycle", "no")).prohibited());
	}

	@Test
	@DisplayName("only plain numbers are read as a limit")
	void parseSpeed() {
		assertEquals(50, SpeedLimitPolicy.parseSpeed("50 km/h"));
		assertEquals(48, SpeedLimitPolicy.parseSpeed("30 mph"));
		assertNull(SpeedLimitPolicy.parseSpeed("50;80"));
		assertNull(SpeedLimitPolicy.parseSpeed("signals"));
		assertNull(SpeedLimitPolicy.parseSpeed("0"));
	}
}
