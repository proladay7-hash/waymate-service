package com.waymate.service.traffic;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.waymate.service.common.AsyncConfig;
import com.waymate.service.common.GeoUtils.BoundingBox;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Serves map data in fixed squares of about 3 km, so riders in the same area share one download.
 *
 * <p>Lookup order: memory, Redis, OpenStreetMap. Simultaneous requests for the same square wait for one
 * download, and a square whose download failed is not retried for a minute.
 */
@Service
@Slf4j
public class MapTileService {

	private static final double TILE_DEGREES = 0.03;
	/** A dense city square takes 1-2 MB as objects, so this bounds the memory to roughly 100 MB. */
	private static final int MEMORY_TILES = 64;
	private static final long RETRY_DELAY_MS = 60_000;
	private static final String KEY_PREFIX = "traffic:tile:v2:";

	private final OverpassClient overpassClient;
	private final StringRedisTemplate redisTemplate;
	private final ObjectMapper objectMapper;
	private final TrafficProperties properties;
	private final Executor executor;

	private final Map<TileId, MapTile> memory = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<TileId, MapTile> eldest) {
			return size() > MEMORY_TILES;
		}
	});
	private final Map<TileId, CompletableFuture<Void>> inFlight = new ConcurrentHashMap<>();
	private final Map<TileId, Long> failedAt = new ConcurrentHashMap<>();

	record TileId(int y, int x) {

		static List<TileId> covering(BoundingBox area) {
			List<TileId> ids = new ArrayList<>();
			for (int y = index(area.south()); y <= index(area.north()); y++) {
				for (int x = index(area.west()); x <= index(area.east()); x++) {
					ids.add(new TileId(y, x));
				}
			}
			return ids;
		}

		private static int index(double degrees) {
			return (int) Math.floor(degrees / TILE_DEGREES);
		}

		BoundingBox bounds() {
			return new BoundingBox(y * TILE_DEGREES, x * TILE_DEGREES, (y + 1) * TILE_DEGREES, (x + 1) * TILE_DEGREES);
		}

		String redisKey() {
			return KEY_PREFIX + y + ":" + x;
		}
	}

	/** @param complete false when some squares could not be loaded in time; the caller should ask again */
	public record Tiles(Collection<MapTile> tiles, boolean complete) {
	}

	public MapTileService(
		OverpassClient overpassClient,
		StringRedisTemplate redisTemplate,
		ObjectMapper objectMapper,
		TrafficProperties properties,
		@Qualifier(AsyncConfig.TRAFFIC_EXECUTOR) Executor executor
	) {
		this.overpassClient = overpassClient;
		this.redisTemplate = redisTemplate;
		this.objectMapper = objectMapper;
		this.properties = properties;
		this.executor = executor;
	}

	public Tiles load(BoundingBox area) {
		List<TileId> wanted = TileId.covering(area);
		Map<TileId, MapTile> found = lookup(wanted);
		List<TileId> missing = wanted.stream().filter(id -> !found.containsKey(id)).toList();
		if (!missing.isEmpty()) {
			waitFor(download(missing));
			found.putAll(lookup(missing));
		}

		long staleBefore = System.currentTimeMillis() - properties.getRefreshAfter().toMillis();
		List<TileId> stale = found.entrySet().stream()
			.filter(entry -> entry.getValue().fetchedAt() < staleBefore)
			.map(Map.Entry::getKey)
			.toList();
		if (!stale.isEmpty()) {
			download(stale);
		}
		return new Tiles(found.values(), found.size() == wanted.size());
	}

	private Map<TileId, MapTile> lookup(List<TileId> ids) {
		Map<TileId, MapTile> found = new HashMap<>();
		List<TileId> notInMemory = new ArrayList<>();
		for (TileId id : ids) {
			MapTile tile = memory.get(id);
			if (tile != null) {
				found.put(id, tile);
			} else {
				notInMemory.add(id);
			}
		}
		if (notInMemory.isEmpty()) {
			return found;
		}
		try {
			List<String> values = redisTemplate.opsForValue().multiGet(notInMemory.stream().map(TileId::redisKey).toList());
			for (int i = 0; values != null && i < notInMemory.size(); i++) {
				if (values.get(i) != null) {
					MapTile tile = decode(values.get(i));
					memory.put(notInMemory.get(i), tile);
					found.put(notInMemory.get(i), tile);
				}
			}
		} catch (Exception e) {
			log.warn("Could not read map tiles from Redis: {}", e.getMessage());
		}
		return found;
	}

	/** Starts one download for the squares nobody is loading yet; returns the futures to wait for. */
	private List<CompletableFuture<Void>> download(List<TileId> ids) {
		List<CompletableFuture<Void>> futures = new ArrayList<>();
		List<TileId> mine = new ArrayList<>();
		CompletableFuture<Void> own = new CompletableFuture<>();
		for (TileId id : ids) {
			Long failure = failedAt.get(id);
			if (failure != null && System.currentTimeMillis() - failure < RETRY_DELAY_MS) {
				continue;
			}
			CompletableFuture<Void> other = inFlight.putIfAbsent(id, own);
			if (other == null) {
				mine.add(id);
			} else {
				futures.add(other);
			}
		}
		if (!mine.isEmpty()) {
			futures.add(own);
			try {
				executor.execute(() -> fetchAndStore(mine, own));
			} catch (RuntimeException e) {
				finish(mine, own);
				throw e;
			}
		}
		return futures;
	}

	private void fetchAndStore(List<TileId> ids, CompletableFuture<Void> done) {
		try {
			OverpassParser.Result result = overpassClient.fetch(ids.stream().map(TileId::bounds).toList());
			for (TileId id : ids) {
				BoundingBox bounds = id.bounds();
				store(id, new MapTile(System.currentTimeMillis(),
					result.roads().stream().filter(road -> road.touches(bounds)).toList(),
					result.points().stream().filter(point -> point.isInside(bounds)).toList()));
				failedAt.remove(id);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			long now = System.currentTimeMillis();
			failedAt.values().removeIf(time -> now - time > RETRY_DELAY_MS);
			ids.forEach(id -> failedAt.put(id, now));
			log.warn("Could not load map data for {} tile(s): {}", ids.size(), e.toString());
		} finally {
			finish(ids, done);
		}
	}

	private void finish(List<TileId> ids, CompletableFuture<Void> done) {
		ids.forEach(id -> inFlight.remove(id, done));
		done.complete(null);
	}

	private void store(TileId id, MapTile tile) {
		memory.put(id, tile);
		try {
			redisTemplate.opsForValue().set(id.redisKey(), encode(tile), properties.getKeepFor());
		} catch (Exception e) {
			log.warn("Could not store map tile in Redis: {}", e.getMessage());
		}
	}

	private void waitFor(List<CompletableFuture<Void>> futures) {
		if (futures.isEmpty()) {
			return;
		}
		try {
			CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
				.get(properties.getMaxWait().toMillis(), TimeUnit.MILLISECONDS);
		} catch (TimeoutException e) {
			log.debug("Map data still loading");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (ExecutionException e) {
			log.warn("Map data download failed: {}", e.getMessage());
		}
	}

	/** Compressed because road data is very repetitive: this saves about 80 % of the Redis memory. */
	private String encode(MapTile tile) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
			objectMapper.writeValue(gzip, tile);
		}
		return Base64.getEncoder().encodeToString(bytes.toByteArray());
	}

	private MapTile decode(String value) throws IOException {
		try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(value)))) {
			return objectMapper.readValue(gzip, MapTile.class);
		}
	}
}
