package com.waymate.service.map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.common.GeoUtils.BoundingBox;
import com.waymate.service.map.MapServerClient.Answer;
import com.waymate.service.map.PlaceService.Place;
import com.waymate.service.map.PlaceService.PlaceType;
import com.waymate.service.map.PlaceService.Places;
import com.waymate.service.traffic.OverpassClient;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlaceServiceTest {

	private static final BoundingBox AREA = new BoundingBox(10.701, 106.601, 10.74, 106.64);
	private static final String ANSWER = """
		{"elements":[
		 {"type":"node","id":1,"lat":10.72,"lon":106.62,"tags":{"amenity":"fuel","operator":"Petrolimex"}},
		 {"type":"way","id":2,"center":{"lat":10.721,"lon":106.62},"tags":{"tourism":"hotel","name":"Hoa Mai","phone":"0123"}},
		 {"type":"node","id":3,"lat":10.72,"lon":106.62,"tags":{"amenity":"restaurant"}},
		 {"type":"node","id":4,"lat":10.749,"lon":106.62,"tags":{"amenity":"fuel"}},
		 {"type":"node","id":5,"lat":10.73,"lon":106.62,"tags":{"shop":"motorcycle_repair"}},
		 {"type":"node","id":6,"lat":10.73,"lon":106.62,"tags":{"shop":"bakery","name":"Bánh"}}]}
		""";

	private final ObjectMapper json = new ObjectMapper();
	private final Map<String, Object> cache = new HashMap<>();
	private final MapServerClient client = mock(MapServerClient.class);
	private final OverpassClient overpass = mock(OverpassClient.class);
	private final PlaceService service = new PlaceService(new MapProperties(), client, overpass, Runnable::run);

	@BeforeEach
	void setUp() {
		when(client.readCache(anyString(), eq(Place[].class)))
			.thenAnswer(call -> Optional.ofNullable(cache.get(call.<String>getArgument(0)))
				.map(places -> ((List<?>) places).toArray(Place[]::new)));
		doAnswer(call -> cache.put(call.getArgument(0), call.getArgument(1))).when(client).writeCache(anyString(), any(), any());
	}

	@Test
	@DisplayName("only the wanted kinds inside the area are returned, and the map is loaded once")
	void listsPlaces() throws Exception {
		when(overpass.run(anyString())).thenReturn(json.readTree(ANSWER));

		Places places = service.inArea(AREA, Set.of(PlaceType.FUEL, PlaceType.HOTEL, PlaceType.FOOD));
		assertTrue(places.complete());
		assertEquals(Set.of("n1", "w2"), Set.copyOf(places.places().stream().map(Place::id).toList()));
		assertEquals("n5", service.inArea(AREA, Set.of(PlaceType.REPAIR)).places().getFirst().id());
		verify(overpass, times(1)).run(anyString());
	}

	@Test
	@DisplayName("a failed download is reported as incomplete and not repeated at once")
	void failedDownload() throws Exception {
		when(overpass.run(anyString())).thenThrow(new IOException("HTTP 504"));
		assertFalse(service.inArea(AREA, Set.of(PlaceType.FUEL)).complete());
		assertFalse(service.inArea(AREA, Set.of(PlaceType.FUEL)).complete());
		verify(overpass, times(1)).run(anyString());
	}

	@Test
	@DisplayName("an area that is too large or upside down is refused")
	void refusesArea() {
		assertThrows(IllegalArgumentException.class, () -> service.inArea(new BoundingBox(10, 106, 12, 108), Set.of(PlaceType.FUEL)));
		assertThrows(IllegalArgumentException.class, () -> service.inArea(new BoundingBox(11, 106, 10, 107), Set.of(PlaceType.FUEL)));
	}

	@Test
	@DisplayName("search results have a readable address, and the exact position is not passed on")
	void searches() throws Exception {
		when(client.get(anyString())).thenAnswer(call -> {
			assertTrue(call.<String>getArgument(0).endsWith("&q=Ch%E1%BB%A3&lat=10.77&lon=106.70"), call.<String>getArgument(0));
			return new Answer(200, json.readTree("""
				{"features":[{"geometry":{"coordinates":[106.698,10.772]},"properties":{"osm_type":"N","osm_id":7,"name":"Chợ Bến Thành",
				"street":"Lê Lợi","city":"Thành phố Hồ Chí Minh","country":"Việt Nam"}}]}"""));
		});
		Place place = service.search(" Chợ ", 10.7725123, 106.6980456).getFirst();
		assertEquals("Lê Lợi, Thành phố Hồ Chí Minh, Việt Nam", place.address());
		assertEquals(10.772, place.lat());
		assertTrue(service.search("a", null, null).isEmpty());
	}
}
