package dev.rightshand.map;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import xaero.common.XaeroMinimapSession;
import xaero.common.minimap.highlight.AbstractHighlighter;
import xaero.common.minimap.highlight.DimensionHighlighterHandler;
import xaero.hud.minimap.info.render.compile.InfoDisplayCompiler;

/** Colors regions on Xaero's Minimap where it draws by itself, which is without the world map and in caves. */
public final class MinimapHighlighter extends AbstractHighlighter {
	/** The minimap works in squares of 512 blocks. */
	private static final int SHIFT = 9;

	public MinimapHighlighter() {
		super(false);
	}

	static void refresh() {
		XaeroMinimapSession session = XaeroMinimapSession.getCurrentSession();
		if (session == null || session.getMinimapProcessor() == null) return;
		DimensionHighlighterHandler handler = session.getMinimapProcessor().getMinimapWriter().getDimensionHighlightHandler();
		if (handler != null) handler.requestRefresh();
	}

	private static String name(ResourceKey<Level> dimension) {
		return dimension.identifier().toString();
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
	public void addBlockHighlightTooltips(InfoDisplayCompiler compiler, ResourceKey<Level> dimension, int blockX, int blockZ, int width) { }
}
