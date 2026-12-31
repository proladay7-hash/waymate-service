package com.waymate.service.map;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PolylineTest {

	/** Example from Google's description of the format. */
	private static final String EXAMPLE = "_p~iF~ps|U_ulLnnqC_mqNvxq`@";

	@Test
	@DisplayName("Google's example is read and written")
	void example() {
		List<double[]> points = Polyline.decode(EXAMPLE, 5);
		assertArrayEquals(new double[] {38.5, -120.2}, points.get(0), 1e-9);
		assertArrayEquals(new double[] {43.252, -126.453}, points.get(2), 1e-9);
		assertEquals(EXAMPLE, Polyline.encode(points, 5));
	}

	@Test
	@DisplayName("a cut or foreign text is refused")
	void invalid() {
		assertThrows(IllegalArgumentException.class, () -> Polyline.decode("_p~iF~ps|", 5));
		assertThrows(IllegalArgumentException.class, () -> Polyline.decode("\u0001\u0002", 5));
	}
}
