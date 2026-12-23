package dev.rightshand.map;

import dev.rightshand.RightsHandClient;
import dev.rightshand.config.ModConfig;
import dev.rightshand.region.PlayerIdentity;
import dev.rightshand.region.Region;
import dev.rightshand.region.RegionColor;
import dev.rightshand.region.TopView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * What the maps show, separate for each dimension. The game's thread puts in what is known, the maps ask from any
 * thread. Knows nothing about a particular map mod.
 */
public final class MapAreas {
	private static final int CACHED_CHUNKS = 4096;
	private static final int[] NOTHING = new int[0];
	private static final int MAX_NAMES = 5;

	/**
	 * @param colored the kinds of regions that have their own color, otherwise 0. Tint and line are in percent
	 * @param global  whether land without a region can be marked
	 */
	private record Style(boolean others, boolean own, int othersColor, int ownColor, int tint, int line, int colored, boolean global) {
		private static Style of(ModConfig config) {
			int kinds = config.shownKinds();
			return new Style((kinds & TopView.DENIED) != 0, (kinds & TopView.OWN) != 0, config.overlayColor, config.ownColor, config.mapTint, config.mapLine,
					config.coloredKinds(), config.showsGlobal());
		}

		private boolean isEmpty() {
			return !this.others && !this.own || this.tint == 0 && this.line == 0;
		}

		private long look() {
			return ((this.others ? this.othersColor + 1L : 0) * 1_000_003 + (this.own ? this.ownColor + 1L : 0)) * 1_000_003 + ((this.colored * 2L + (this.global ? 1 : 0)) * 101L + this.tint) * 101L + this.line;
		}

		/** @param kinds see {@link TopView}. @return the color as the maps want it: blue, green, red, opacity */
		private int color(int kinds) {
			boolean others = this.others && (kinds & TopView.DENIED) != 0;
			boolean own = this.own && (kinds & TopView.OWN) != 0;
			boolean othersLine = others && (kinds & TopView.DENIED_BORDER) != 0;
			boolean ownLine = own && (kinds & TopView.OWN_BORDER) != 0;
			if (!others && !own) return 0;
			// Where both apply, missing rights are the more important information
			int color = othersLine || others && !ownLine ? this.othersColor : this.ownColor;
			if (this.colored != 0) color = RegionColor.rgb(kinds >> TopView.COLOR_SHIFT);
			double seeThrough = 1 - this.tint / 100.0;
			if (othersLine || ownLine) seeThrough *= 1 - this.line / 100.0;
			int opacity = (int) Math.round(255 * (1 - seeThrough));
			return opacity == 0 ? 0 : (color & 0xFF) << 24 | (color >> 8 & 0xFF) << 16 | (color >> 16 & 0xFF) << 8 | opacity;
		}
	}

	/** What one dimension looks like. */
	private record View(TopView areas, Style style, Map<Long, int[]> chunks) {
		private View(TopView areas, Style style) {
			this(areas, style, new ConcurrentHashMap<>());
		}

		private int[] colors(int chunkX, int chunkZ) {
			if (this.chunks.size() >= CACHED_CHUNKS) this.chunks.clear();
			int[] colors = this.chunks.computeIfAbsent((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL, key -> {
				short[] kinds = this.areas.chunk(chunkX, chunkZ, this.style.colored, this.style.global);
				if (kinds == null) return NOTHING;
				int[] result = new int[kinds.length];
				boolean empty = true;
				for (int i = 0; i < kinds.length; i++) {
					result[i] = this.style.color(kinds[i]);
					empty &= result[i] == 0;
				}
				return empty ? NOTHING : result;
			});
			return colors.length == 0 ? null : colors;
		}
	}

	/** Everything the areas of a dimension were made from. */
	private record Source(Object map, int version, PlayerIdentity player, Object right) { }

	private static final Map<String, View> VIEWS = new ConcurrentHashMap<>();
	private static final Map<String, Source> SOURCES = new ConcurrentHashMap<>();
	private static Style style;
	private static final ExecutorService BUILDER = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Rights Hand maps");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY - 1);
		return thread;
	});

	private MapAreas() { }

	/** Shows nothing anymore. */
	public static void clear() {
		if (VIEWS.isEmpty() && SOURCES.isEmpty()) return;
		VIEWS.clear();
		SOURCES.clear();
		MapMods.refresh();
	}

	/**
	 * Only does something if anything changed.
	 *
	 * @param map     where the areas come from
	 * @param version changes when these areas may have changed
	 * @param areas   notes what is needed, what it returns is called in another thread because it can take a while
	 */
	public static void show(String dimension, Object map, int version, PlayerIdentity player, ModConfig config, Supplier<Supplier<TopView>> areas) {
		Source source = new Source(map, version, player, config.right);
		Source old = SOURCES.put(dimension, source);
		if (source.equals(old)) return;
		CompletableFuture.supplyAsync(areas.get(), BUILDER).whenCompleteAsync((built, problem) -> {
			// Something newer is on its way, or the player left
			if (SOURCES.get(dimension) != source) return;
			if (problem != null) {
				RightsHandClient.LOGGER.warn("Could not prepare the regions for the maps", problem);
				return;
			}
			VIEWS.put(dimension, new View(built, style));
			MapMods.refresh();
		}, Minecraft.getInstance());
	}

	/** Whether everything that is known is on the maps, for tests. */
	public static boolean isFinished() {
		return !SOURCES.isEmpty() && VIEWS.keySet().containsAll(SOURCES.keySet());
	}

	/** Takes over colors and switches from the settings. */
	public static void style(ModConfig config) {
		Style now = Style.of(config);
		if (now.equals(style)) return;
		style = now;
		if (VIEWS.isEmpty()) return;
		VIEWS.replaceAll((dimension, view) -> new View(view.areas, now));
		MapMods.refresh();
	}

	private static View view(String dimension) {
		View view = VIEWS.get(dimension);
		return view == null || view.style.isEmpty() ? null : view;
	}

	/** Changes when a square looks different. 0 if there is nothing in it. */
	public static int look(String dimension, int x, int z, int size) {
		View view = view(dimension);
		if (view == null || !view.areas.hasAnything(x, z, size, view.style.global)) return 0;
		return Long.hashCode((view.areas.look(x, z, size) * 1_000_003 + view.style.look()) * 0x9E3779B97F4A7C15L) | 1;
	}

	public static boolean hasAnything(String dimension, int x, int z, int size) {
		View view = view(dimension);
		return view != null && view.areas.hasAnything(x, z, size, view.style.global);
	}

	/** @return a color for each column of the chunk, sorted by z and then x, or null if there is nothing to see */
	public static int[] colors(String dimension, int chunkX, int chunkZ) {
		View view = view(dimension);
		return view == null ? null : view.colors(chunkX, chunkZ);
	}

	/** The names of the regions at a place in the color of the overlay, or null. Old versions of the server plugin tell no names. */
	public static Component names(String dimension, int x, int z) {
		View view = view(dimension);
		if (view == null) return null;
		int[] colors = view.colors(x >> 4, z >> 4);
		int color = colors == null ? 0 : colors[(z & 15) << 4 | x & 15];
		if (color == 0) return null;
		List<String> names = new ArrayList<>();
		for (Region region : view.areas.at(x, z)) if (region.hasName()) names.add(region.id());
		if (names.isEmpty()) return null;
		String text = String.join(", ", names.subList(0, Math.min(names.size(), MAX_NAMES))) + (names.size() > MAX_NAMES ? ", ..." : "");
		int rgb = (color >>> 24) | (color >> 16 & 0xFF) << 8 | (color >> 8 & 0xFF) << 16;
		MutableComponent square = Component.literal("\u25A0 ").withColor(rgb);
		return square.append(Component.literal(text).withStyle(ChatFormatting.WHITE));
	}
}
