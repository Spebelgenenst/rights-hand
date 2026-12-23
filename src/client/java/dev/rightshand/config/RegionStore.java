package dev.rightshand.config;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import dev.rightshand.RightsHandClient;
import dev.rightshand.region.Region;
import dev.rightshand.region.RegionMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Keeps the known region borders of one server on disk, one file per server. */
public final class RegionStore {
	private static final Gson GSON = new Gson();
	private static final String SHAPE = "shape";
	private static final TypeToken<Map<String, List<JsonObject>>> FORMAT = new TypeToken<>() { };
	/** Saves run one after the other, never on the game thread. */
	private static CompletableFuture<Void> lastSave = CompletableFuture.completedFuture(null);

	private final Path file;
	private final Map<String, List<RegionMap.StoredRegion>> stored = new HashMap<>();
	private final Map<String, RegionMap> worlds = new HashMap<>();
	private final Map<String, String> lastWorlds = new HashMap<>();
	private int savedVersion;

	public RegionStore(String server) {
		this.file = ModConfig.directory().resolve("regions").resolve(server.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]", "_") + ".json");
		lastSave.join();
		if (!Files.exists(this.file)) return;
		try {
			Map<String, List<JsonObject>> content = GSON.fromJson(Files.readString(this.file), FORMAT);
			if (content != null) content.forEach((world, regions) -> this.stored.put(world, regions.stream().map(RegionStore::fromJson).toList()));
		} catch (IOException | JsonParseException e) {
			RightsHandClient.LOGGER.warn("Could not read {}, the regions will be asked again", this.file, e);
		}
	}

	/** The outline is an extra entry of the region, so files from before 1.3 still work. */
	private static RegionMap.StoredRegion fromJson(JsonObject json) {
		return new RegionMap.StoredRegion(GSON.fromJson(json, Region.class), GSON.fromJson(json.get(SHAPE), int[].class));
	}

	private static JsonObject toJson(RegionMap.StoredRegion stored) {
		JsonObject json = GSON.toJsonTree(stored.region()).getAsJsonObject();
		if (stored.shape() != null) json.add(SHAPE, GSON.toJsonTree(stored.shape()));
		return json;
	}

	private RegionMap world(String name) {
		return this.worlds.computeIfAbsent(name, key -> {
			RegionMap map = new RegionMap();
			List<RegionMap.StoredRegion> regions = this.stored.get(key);
			if (regions != null) map.restore(regions);
			this.savedVersion += map.version();
			return map;
		});
	}

	/** The world this dimension had last time, or the only stored one. Null if that is not clear. */
	public RegionMap guess(String dimension) {
		String name = this.lastWorlds.get(dimension);
		if (name == null) {
			List<String> candidates = this.stored.keySet().stream().filter(key -> key.endsWith("|" + dimension)).toList();
			if (candidates.size() != 1) return null;
			name = candidates.getFirst();
		}
		return this.world(name);
	}

	public RegionMap world(String world, String dimension) {
		// Behind a proxy several servers can use the same world name, the dimension at least separates some
		String name = world + "|" + dimension;
		this.lastWorlds.put(dimension, name);
		return this.world(name);
	}

	public void saveIfChanged() {
		int version = this.worlds.values().stream().mapToInt(RegionMap::version).sum();
		if (version == this.savedVersion) return;
		this.savedVersion = version;

		Map<String, List<RegionMap.StoredRegion>> content = new HashMap<>(this.stored);
		this.worlds.forEach((name, map) -> content.put(name, map.store()));
		lastSave = lastSave.thenRunAsync(() -> write(this.file, content));
	}

	/** Waits for running saves, for when the game quits. */
	public static void finishSaving() {
		lastSave.join();
	}

	private static void write(Path file, Map<String, List<RegionMap.StoredRegion>> content) {
		try {
			Files.createDirectories(file.getParent());
			Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
			Map<String, List<JsonObject>> json = new HashMap<>();
			content.forEach((world, regions) -> json.put(world, regions.stream().map(RegionStore::toJson).toList()));
			Files.writeString(temporary, GSON.toJson(json));
			Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | RuntimeException e) {
			RightsHandClient.LOGGER.warn("Could not save {}", file, e);
		}
	}
}
