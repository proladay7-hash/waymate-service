package com.waymate.service.map;

import com.waymate.service.common.ForbiddenException;
import com.waymate.service.common.GeoUtils;
import com.waymate.service.identity.User;
import com.waymate.service.identity.RiderDirectory;
import com.waymate.service.map.SharedRouteService.PublishRequest;
import com.waymate.service.map.SharedRouteService.RouteView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SharedRouteServiceTest {

	private final SharedRouteRepository routes = mock(SharedRouteRepository.class);
	private final RiderDirectory users = mock(RiderDirectory.class);
	private final SharedRouteService service = new SharedRouteService(routes, users);
	private final UUID author = UUID.randomUUID();
	private final UUID other = UUID.randomUUID();
	/** 11 km to the north, one point every 111 m. */
	private final List<double[]> path = IntStream.rangeClosed(0, 100).mapToObj(i -> new double[] {10 + i / 1000.0, 106}).toList();

	@BeforeEach
	void setUp() {
		when(users.findById(author)).thenReturn(Optional.of(User.builder().id(author).name("Lan").build()));
		when(routes.save(any())).thenAnswer(call -> call.getArgument(0));
	}

	private PublishRequest request(String name, List<double[]> points) {
		return new PublishRequest(name, null, null, Polyline.encode(points, 5));
	}

	@Test
	@DisplayName("the first and last 300 m stay private, and the name comes from the account")
	void hidesHome() {
		RouteView route = service.publish(author, request("Đèo Prenn", path));
		List<double[]> shared = Polyline.decode(route.path(), 5);
		assertTrue(GeoUtils.distanceKm(10, 106, shared.getFirst()[0], shared.getFirst()[1]) >= SharedRouteService.HIDDEN_KM);
		assertTrue(GeoUtils.distanceKm(10.1, 106, shared.getLast()[0], shared.getLast()[1]) >= SharedRouteService.HIDDEN_KM);
		assertEquals("Lan", route.authorName());
		assertTrue(route.mine());
	}

	@Test
	@DisplayName("names, short routes and broken paths are checked")
	void validates() {
		assertThrows(IllegalArgumentException.class, () -> service.publish(author, request(" ", path)));
		assertThrows(IllegalArgumentException.class, () -> service.publish(author, request("Quá ngắn", path.subList(0, 8))));
		assertThrows(IllegalArgumentException.class, () -> service.publish(author, new PublishRequest("Không có đường", null, null, null)));
		assertThrows(IllegalArgumentException.class, () -> service.publish(author, new PublishRequest("Hỏng", null, null, "_p~iF~ps|")));
		verify(routes, never()).save(any());
	}

	@Test
	@DisplayName("only the author deletes a route, and following your own does not count")
	void ownership() {
		when(routes.findById("r")).thenReturn(Optional.of(SharedRoute.builder().id("r").authorId(author).followCount(4).build()));
		when(routes.addFollow("r", other)).thenReturn(1, 0);
		when(routes.getFollowCount("r")).thenReturn(5L);
		assertThrows(ForbiddenException.class, () -> service.delete(other, "r"));
		verify(routes, never()).delete(any());
		assertEquals(5, service.follow(other, "r"));
		assertEquals(5, service.follow(other, "r"));
		verify(routes).incrementFollowCount("r");
		assertEquals(4, service.follow(author, "r"));
		assertFalse(service.get(other, "r").mine());
	}

	@Test
	@DisplayName("a preview is short and keeps both ends")
	void preview() {
		List<double[]> preview = SharedRouteService.preview(path);
		assertEquals(SharedRouteService.PREVIEW_POINTS, preview.size());
		assertEquals(path.getLast(), preview.getLast());
	}
}
