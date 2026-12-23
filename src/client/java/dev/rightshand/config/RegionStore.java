package dev.rightshand.config;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import dev.rightshand.RightsHandClient;
import dev.rightshand.region.Region;
import dev.rightshand.region.RegionMap;
import dev.rightshand.region.SeenRegions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Keeps the known region borders of one server on disk, one file per server. */
public final class RegionStore {
	private static final Gson GSON = new Gson();
	private static final String SHAPE = "shape";
	private static final String CORNERS = "corners";
	private static final TypeToken<Map<String, List<JsonObject>>> FORMAT = new TypeToken<>() { };
	private static final TypeToken<Map<String, RegionMap.Answers>> ANSWERS = new TypeToken<>() { };
	/** Saves run one after the other, never on the game thread. */
	private static CompletableFuture<Void> lastSave = CompletableFuture.completedFuture(null);

	private final Path file;
	private final Map<String, List<RegionMap.StoredRegion>> stored = new HashMap<>();
	private final Map<String, RegionMap> worlds = new HashMap<>();
	private final Map<String, String> lastWorlds = new HashMap<>();
	private int savedVersion;
	/** What the server plugin told, by dimension. In a file of its own, because it has no names and looks different. */
	private final Path seenFile;
	private final Map<String, SeenRegions> seen = new HashMap<>();
	private int savedSeen;
	/** What the server answered where and when, by world and what it looks like. */
	private final Path answersFile;
	private final Map<String, RegionMap.Answers> answers = new HashMap<>();
	/** The key in there for each world of this visit. */
	private final Map<String, String> answered = new HashMap<>();

	/** Everything else may only be used when this is done. */
	private final CompletableFuture<Void> loading;

	/** Reads the files in another thread, joining should not take longer because of them. See {@link #isReady}. */
	public RegionStore(String server) {
		String name = server.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
		Path directory = ModConfig.directory().resolve("regions");
		this.file = directory.resolve(name + ".json");
		this.seenFile = directory.resolve(name + ".seen.json");
		this.answersFile = directory.resolve(name + ".answers.json");
		this.loading = lastSave.thenRunAsync(this::load);
	}

	private void load() {
		read(this.answersFile, ANSWERS, this.answers::put);
		read(this.file, FORMAT, (world, regions) -> this.stored.put(world, regions.stream().map(RegionStore::fromJson).toList()));
		read(this.seenFile, FORMAT, (dimension, regions) -> this.seen(dimension).restore(regions.stream().map(RegionStore::exactFromJson).toList()));
		// Also takes a while with many regions
		this.stored.keySet().forEach(this::world);
	}

	public boolean isReady() {
		return this.loading.isDone();
	}

	/** Waits until the files are read. */
	public RegionStore ready() {
		this.loading.join();
		return this;
	}

	private static <T> void read(Path file, TypeToken<Map<String, T>> format, BiConsumer<String, T> target) {
		if (!Files.exists(file)) return;
		try {
			Map<String, T> content = GSON.fromJson(Files.readString(file), format);
			if (content != null) content.forEach(target);
		} catch (IOException | RuntimeException e) {
			RightsHandClient.LOGGER.warn("Could not read {}, the regions will be asked again", file, e);
		}
	}

	private static RegionMap.ExactRegion exactFromJson(JsonObject json) {
		return new RegionMap.ExactRegion(GSON.fromJson(json, Region.class), GSON.fromJson(json.get(CORNERS), int[].class));
	}

	private static JsonObject toJson(RegionMap.ExactRegion exact) {
		JsonObject json = GSON.toJsonTree(exact.region()).getAsJsonObject();
		if (exact.corners() != null) json.add(CORNERS, GSON.toJsonTree(exact.corners()));
		return json;
	}

	/** Where the regions from the server plugin are remembered. */
	public SeenRegions seen(String dimension) {
		return this.seen.computeIfAbsent(dimension, key -> new SeenRegions());
	}

	/** Every dimension something is known about. */
	public Set<String> dimensions() {
		Set<String> dimensions = new TreeSet<>(this.seen.keySet());
		for (Set<String> worlds : List.of(this.stored.keySet(), this.worlds.keySet())) {
			for (String world : worlds) dimensions.add(world.substring(world.lastIndexOf('|') + 1));
		}
		return dimensions;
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

	/** @param looks tells apart worlds with the same name. Old answers of the server only count if it is the same */
	public RegionMap world(String world, String dimension, String looks, long now) {
		// Behind a proxy several servers can use the same world name, the dimension at least separates some
		String name = world + "|" + dimension;
		this.lastWorlds.put(dimension, name);
		RegionMap map = this.world(name);
		String answersName = name + "|" + looks;
		if (!answersName.equals(this.answered.put(name, answersName))) {
			RegionMap.Answers old = this.answers.get(answersName);
			if (old != null) map.restoreAnswers(old, now, System.currentTimeMillis() - now);
		}
		return map;
	}

	public void saveIfChanged(long now) {
		this.ready();
		int seenVersion = this.seen.values().stream().mapToInt(SeenRegions::version).sum();
		if (seenVersion != this.savedSeen) {
			this.savedSeen = seenVersion;
			Map<String, Collection<RegionMap.ExactRegion>> content = new HashMap<>();
			this.seen.forEach((dimension, regions) -> content.put(dimension, regions.all()));
			lastSave = lastSave.thenRunAsync(() -> write(this.seenFile, () -> toJson(content, RegionStore::toJson)));
		}
		int version = this.worlds.values().stream().mapToInt(RegionMap::version).sum();
		if (version == this.savedVersion) return;
		this.savedVersion = version;

		Map<String, List<RegionMap.StoredRegion>> content = new HashMap<>(this.stored);
		this.worlds.forEach((name, map) -> content.put(name, map.store()));
		this.answered.forEach((name, answersName) -> this.answers.put(answersName, this.worlds.get(name).answers(now, System.currentTimeMillis() - now)));
		this.answers.values().removeIf(RegionMap.Answers::isEmpty);
		Map<String, RegionMap.Answers> answers = new HashMap<>(this.answers);
		lastSave = lastSave.thenRunAsync(() -> {
			write(this.file, () -> toJson(content, RegionStore::toJson));
			write(this.answersFile, () -> answers);
		});
	}

	/** Waits for running saves, for when the game quits. */
	public static void finishSaving() {
		lastSave.join();
	}

	private static <T> Map<String, List<JsonObject>> toJson(Map<String, ? extends Collection<T>> content, Function<T, JsonObject> converter) {
		Map<String, List<JsonObject>> json = new HashMap<>();
		content.forEach((world, regions) -> json.put(world, regions.stream().map(converter).toList()));
		return json;
	}

	private static void write(Path file, Supplier<Object> content) {
		try {
			Files.createDirectories(file.getParent());
			Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(temporary, GSON.toJson(content.get()));
			Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | RuntimeException e) {
			RightsHandClient.LOGGER.warn("Could not save {}", file, e);
		}
	}
}
