package dev.rightshand.map;

import dev.rightshand.RightsHandClient;
import java.util.List;
import java.util.function.Supplier;
import net.fabricmc.loader.api.FabricLoader;

/**
 * The connection to Xaero's Minimap and Xaero's World Map. Both are optional, and nothing may break when a new version
 * of them looks different inside. The classes that need them are only loaded from here and from the mixins.
 */
public final class MapMods {
	private static final boolean WORLD_MAP = FabricLoader.getInstance().isModLoaded("xaeroworldmap");
	private static final boolean MINIMAP = FabricLoader.getInstance().isModLoaded("xaerominimap") || FabricLoader.getInstance().isModLoaded("xaerobetterpvp");
	private static boolean failed;
	private static boolean namesFailed;

	private MapMods() { }

	public static boolean isInstalled() {
		return WORLD_MAP || MINIMAP;
	}

	/** Whether names of regions can be shown, only the minimap has waypoints. */
	public static boolean hasWaypoints() {
		return MINIMAP;
	}

	/** Shows exactly these names. Can be called in every tick. */
	public static void showNames(List<RegionLabel> labels) {
		if (MINIMAP) attemptNames(() -> {
			RegionWaypoints.show(labels);
			return null;
		}, null);
	}

	/** The names of all regions that are waypoints right now, for tests. */
	public static List<String> shownNames() {
		return MINIMAP ? attemptNames(() -> RegionWaypoints.all().stream().map(waypoint -> waypoint.getName()).toList(), List.of()) : List.of();
	}

	/** @param otherwise what to return if this does not work with the installed version */
	public static <T> T attemptNames(Supplier<T> task, T otherwise) {
		if (namesFailed) return otherwise;
		try {
			return task.get();
		} catch (RuntimeException | LinkageError e) {
			RightsHandClient.LOGGER.warn("Cannot show the names of regions with Xaero's Minimap, its version is not supported", e);
			namesFailed = true;
			return otherwise;
		}
	}

	/** Lets the maps ask again. They only draw again what looks different. */
	static void refresh() {
		if (failed) return;
		attempt(() -> {
			if (WORLD_MAP) WorldMapHighlighter.refresh();
			if (MINIMAP) MinimapHighlighter.refresh();
		});
	}

	public static void attempt(Runnable task) {
		try {
			task.run();
		} catch (RuntimeException | LinkageError e) {
			if (!failed) RightsHandClient.LOGGER.warn("Cannot show regions on Xaero's maps, their version is not supported", e);
			failed = true;
		}
	}
}
