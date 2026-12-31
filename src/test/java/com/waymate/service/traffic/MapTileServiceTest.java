package com.waymate.service.traffic;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.common.GeoUtils.BoundingBox;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class MapTileServiceTest {

	private static final BoundingBox ONE_TILE = new BoundingBox(10.771, 106.681, 10.772, 106.682);

	private final OverpassClient overpass = mock(OverpassClient.class);
	private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
	private final Map<String, String> stored = new HashMap<>();

	@BeforeEach
	void setUp() {
		ValueOperations<String, String> values = mock(ValueOperations.class);
		when(redis.opsForValue()).thenReturn(values);
		when(values.multiGet(anyCollection())).thenAnswer(inv -> {
			List<String> keys = List.copyOf(inv.getArgument(0));
			return new java.util.ArrayList<>(keys.stream().map(stored::get).toList());
		});
		org.mockito.Mockito.doAnswer(inv -> stored.put(inv.getArgument(0), inv.getArgument(1)))
			.when(values).set(anyString(), anyString(), any(java.time.Duration.class));
	}

	private MapTileService newInstance() {
		return new MapTileService(overpass, redis, new ObjectMapper(), new TrafficProperties(), Runnable::run);
	}

	@Test
	@DisplayName("one download serves later requests, and other servers through Redis")
	void cachesTiles() throws Exception {
		MapTile.Road road = new MapTile.Road(1, Map.of("highway", "primary"), new double[] {10.771, 106.681, 10.772, 106.682});
		when(overpass.fetch(anyCollection())).thenReturn(new OverpassParser.Result(List.of(road), List.of()));

		MapTileService first = newInstance();
		assertTrue(first.load(ONE_TILE).complete());
		assertTrue(first.load(ONE_TILE).complete());
		MapTileService.Tiles onOtherServer = newInstance().load(ONE_TILE);

		assertEquals(1, onOtherServer.tiles().iterator().next().roads().size());
		verify(overpass, times(1)).fetch(anyCollection());
	}

	@Test
	@DisplayName("a failing map server yields an incomplete answer and is not hammered")
	void survivesFailure() throws Exception {
		when(overpass.fetch(anyCollection())).thenThrow(new IOException("down"));

		MapTileService service = newInstance();
		assertFalse(service.load(ONE_TILE).complete());
		assertFalse(service.load(ONE_TILE).complete());
		verify(overpass, times(1)).fetch(anyCollection());
	}
}
