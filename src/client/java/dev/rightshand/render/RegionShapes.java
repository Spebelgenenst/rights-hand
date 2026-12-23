package dev.rightshand.render;

import dev.rightshand.config.ModConfig;
import dev.rightshand.map.RegionLabel;
import dev.rightshand.region.Outline;
import dev.rightshand.region.PlayerIdentity;
import dev.rightshand.region.Region;
import dev.rightshand.region.RegionColor;
import dev.rightshand.region.RegionMap;
import dev.rightshand.region.Right;
import dev.rightshand.region.RightsGrid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** The whole regions around the player, for everything that is not just drawn on the ground: the grid and the names. */
public final class RegionShapes {
	/** Taller regions have no middle anybody would look for, their names float at the height of the player. */
	private static final int TALL = 48;

	/** Everything the list depends on. */
	private record Source(RegionMap map, int version, PlayerIdentity player, Right right, int kinds, boolean colored, int radius, BlockPos chunk) { }

	/** @param outline null until it is ready */
	record Shape(Region region, int kind, Outline outline) {
		/** @return the color when each region has its own, see {@link RegionColor} */
		private int color() {
			return RegionColor.of(this.region.id());
		}

		int rgb(ModConfig config) {
			if (config.coloredKinds() != 0) return RegionColor.rgb(this.color());
			return this.kind == RightsGrid.OWN ? config.ownColor : config.overlayColor;
		}
	}

	private record Known(int version, Outline outline) { }

	private static Source source;
	private static List<Shape> shapes = List.of();
	private static Map<String, Known> outlines = new HashMap<>();
	/** Counts up when an outline of the list is ready. */
	private static int ready;
	private static int readyBefore;

	private RegionShapes() { }

	public static void clear() {
		source = null;
		shapes = List.of();
		outlines = new HashMap<>();
	}

	/** Has to be called in every tick, but mostly does nothing. */
	public static void tick(BlockPos player, RegionMap map, PlayerIdentity identity, ModConfig config) {
		int radius = config.overlayRange == 0 ? Minecraft.getInstance().options.getEffectiveRenderDistance() * 16 : config.overlayRange;
		BlockPos chunk = new BlockPos(player.getX() >> 4, player.getY() >> 4, player.getZ() >> 4);
		Source now = new Source(map, map.areaVersion(), identity, config.right, config.shownKinds(), config.coloredKinds() != 0, radius, chunk);
		if (now.equals(source) && ready == readyBefore) return;
		source = now;
		readyBefore = ready;

		Map<String, Known> before = outlines;
		outlines = new HashMap<>();
		List<Shape> found = new ArrayList<>();
		int x = chunk.getX() * 16 - radius;
		int z = chunk.getZ() * 16 - radius;
		for (RegionMap.Marked marked : map.marked(x, z, radius * 2 + 16, identity, config.right, now.kinds, now.colored)) {
			Region region = marked.region();
			if (region.minY() > chunk.getY() * 16 + 15 + radius || region.maxY() < chunk.getY() * 16 - radius) continue;
			int version = map.outlineVersion(region);
			Known known = before.get(region.id());
			if (known == null || known.version != version) {
				// The old outline stays until the new one is ready
				Outline old = known == null ? null : known.outline;
				known = new Known(version, old);
				Supplier<Outline> outline = map.outline(region);
				if (region.type() == Region.Type.POLYGON) {
					AreaOverlay.inBackground(() -> {
						Outline result = outline.get();
						Minecraft.getInstance().execute(() -> finish(region.id(), version, result));
					});
				} else {
					known = new Known(version, outline.get());
				}
			}
			outlines.put(region.id(), known);
			found.add(new Shape(region, marked.kind(), known.outline));
		}
		shapes = List.copyOf(found);
	}

	private static void finish(String id, int version, Outline outline) {
		Known known = outlines.get(id);
		if (known == null || known.version != version) return;
		outlines.put(id, new Known(version, outline));
		ready++;
	}

	static List<Shape> all() {
		return shapes;
	}

	/** Number of regions, for tests. */
	public static int size() {
		return shapes.size();
	}

	/** The names of the regions and where their middle is. */
	public static List<RegionLabel> labels(ModConfig config) {
		List<RegionLabel> labels = new ArrayList<>();
		for (Shape shape : shapes) {
			Region region = shape.region;
			if (!region.hasName() || shape.outline == null || shape.outline.floors().isEmpty()) continue;
			int[] center = shape.outline.center();
			int color = config.coloredKinds() != 0 ? shape.color() : RegionColor.closest(shape.rgb(config));
			boolean tall = region.maxY() - region.minY() >= TALL;
			labels.add(new RegionLabel(region.id(), center[0] >> 1, region.minY() + region.maxY() + 1 >> 1, center[1] >> 1, !tall, color));
		}
		return labels;
	}
}
