package dev.rightshand.map;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import xaero.map.WorldMapSession;
import xaero.map.highlight.AbstractHighlighter;

/** Colors regions on Xaero's World Map, and on his minimap if both are installed. */
public final class WorldMapHighlighter extends AbstractHighlighter {
	/** The world map works in squares of 512 blocks. */
	private static final int SHIFT = 9;

	public WorldMapHighlighter() {
		// Only where the map was explored
		super(false);
	}

	static void refresh() {
		WorldMapSession session = WorldMapSession.getCurrentSession();
		if (session != null && session.getMapProcessor() != null && session.getMapProcessor().getMapWorld() != null) {
			session.getMapProcessor().getMapWorld().clearAllCachedHighlightHashes();
		}
	}

	private static String name(ResourceKey<Level> dimension) {
		return dimension.identifier().toString();
	}

	@Override
	public int calculateRegionHash(ResourceKey<Level> dimension, int regionX, int regionZ) {
		return MapAreas.look(name(dimension), regionX << SHIFT, regionZ << SHIFT, 1 << SHIFT);
	}

	@Override
	public boolean regionHasHighlights(ResourceKey<Level> dimension, int regionX, int regionZ) {
		return MapAreas.hasAnything(name(dimension), regionX << SHIFT, regionZ << SHIFT, 1 << SHIFT);
	}

	@Override
	public boolean chunkIsHighlit(ResourceKey<Level> dimension, int chunkX, int chunkZ) {
		return MapAreas.colors(name(dimension), chunkX, chunkZ) != null;
	}

	@Override
	public int[] getChunkHighlitColor(ResourceKey<Level> dimension, int chunkX, int chunkZ) {
		return MapAreas.colors(name(dimension), chunkX, chunkZ);
	}

	@Override
	public Component getBlockHighlightSubtleTooltip(ResourceKey<Level> dimension, int blockX, int blockZ) {
		return MapAreas.names(name(dimension), blockX, blockZ);
	}

	@Override
	public Component getBlockHighlightBluntTooltip(ResourceKey<Level> dimension, int blockX, int blockZ) {
		return null;
	}

	@Override
	public void addMinimapBlockHighlightTooltips(List<Component> list, ResourceKey<Level> dimension, int blockX, int blockZ, int width) { }
}
