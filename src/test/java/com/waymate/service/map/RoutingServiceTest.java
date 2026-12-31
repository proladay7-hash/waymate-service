package com.waymate.service.map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.map.MapServerClient.Answer;
import com.waymate.service.map.RoutingService.Point;
import com.waymate.service.map.RoutingService.Route;
import com.waymate.service.map.RoutingService.RouteRequest;
import com.waymate.service.map.RoutingService.Turn;
import com.waymate.service.traffic.VehicleType;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoutingServiceTest {

	private final MapServerClient client = mock(MapServerClient.class);
	private final ObjectMapper json = new ObjectMapper();
	private final RoutingService service = new RoutingService(new MapProperties(), client, json);
	private final Point a = new Point(10.77, 106.69, true);
	private final Point via = new Point(10.78, 106.70, false);
	private final Point b = new Point(10.80, 106.71, true);

	@BeforeEach
	void setUp() {
		when(client.readCache(anyString(), any())).thenReturn(Optional.empty());
	}

	private void answer(int status, String body) throws Exception {
		when(client.post(anyString(), any())).thenReturn(new Answer(status, json.readTree(body)));
	}

	private JsonNode sent() {
		ArgumentCaptor<JsonNode> body = ArgumentCaptor.forClass(JsonNode.class);
		verify(client).post(anyString(), body.capture());
		return body.getValue();
	}

	private static String leg(List<double[]> shape, String maneuvers) {
		return "{\"shape\":\"%s\",\"maneuvers\":[%s]}".formatted(Polyline.encode(shape, 6).replace("\\", "\\\\"), maneuvers);
	}

	@Test
	@DisplayName("legs become one path and the turns keep their place in it")
	void joinsLegs() throws Exception {
		String first = leg(List.of(new double[] {10, 106}, new double[] {10.1, 106}, new double[] {10.2, 106}),
			"{\"type\":1,\"begin_shape_index\":0,\"length\":20,\"time\":60,\"instruction\":\"Đi\"}");
		String second = leg(List.of(new double[] {10.2, 106}, new double[] {10.3, 106}),
			"{\"type\":10,\"begin_shape_index\":0,\"length\":11.5,\"time\":30,\"instruction\":\"Rẽ phải vào Lê Lai/Đường Lê Lai.\","
				+ "\"street_names\":[\"Lê Lai\",\"Đường Lê Lai\"]},{\"type\":4,\"begin_shape_index\":1,\"instruction\":\"Đến nơi\"}");
		answer(200, "{\"trip\":{\"summary\":{\"length\":31.5,\"time\":90},\"legs\":[" + first + "," + second + "]}}");

		Route route = service.plan(new RouteRequest(List.of(a, b), VehicleType.MOTORCYCLE, "vi")).routes().getFirst();

		assertEquals(4, Polyline.decode(route.path(), 5).size());
		assertEquals(31_500, route.distanceMeters());
		assertEquals(List.of(0, 2, 3), route.steps().stream().map(RoutingService.Step::pathIndex).toList());
		assertEquals("Rẽ phải vào Lê Lai.", route.steps().get(1).instruction());
		assertEquals(Turn.ARRIVE, route.steps().get(2).type());
	}

	@Test
	@DisplayName("motorcycles are kept off expressways and pass by via points")
	void motorcycleRequest() throws Exception {
		answer(200, "{\"trip\":{\"legs\":[]}}");
		service.plan(new RouteRequest(List.of(a, via, b), null, null));
		JsonNode body = sent();
		assertEquals("motorcycle", body.path("costing").asText());
		assertEquals(0, body.at("/costing_options/motorcycle/use_highways").asInt(-1));
		assertEquals("through", body.at("/locations/1/type").asText());
		assertEquals("break", body.at("/locations/2/type").asText());
		assertEquals("vi-VN", body.at("/directions_options/language").asText());
		assertTrue(body.path("alternates").isMissingNode());
	}

	@Test
	@DisplayName("requests that cannot work are refused with a clear message")
	void refuses() throws Exception {
		assertThrows(IllegalArgumentException.class, () -> service.plan(new RouteRequest(List.of(a), VehicleType.CAR, "vi")));
		assertThrows(IllegalArgumentException.class, () -> service.plan(new RouteRequest(Collections.nCopies(26, a), VehicleType.CAR, "vi")));
		assertThrows(IllegalArgumentException.class,
			() -> service.plan(new RouteRequest(List.of(a, new Point(95, 0, true)), VehicleType.CAR, "vi")));
		answer(400, "{\"error_code\":442}");
		assertEquals("There is no road between these places.", assertThrows(IllegalArgumentException.class,
			() -> service.plan(new RouteRequest(List.of(a, b), VehicleType.CAR, "vi"))).getMessage());
	}
}
