package dev.rightshand.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.rightshand.RightsHandClient;
import dev.rightshand.config.ModConfig;
import dev.rightshand.mixin.RenderTypeAccessor;
import dev.rightshand.region.PlayerIdentity;
import dev.rightshand.region.RegionMap;
import dev.rightshand.region.Right;
import dev.rightshand.region.RightsGrid;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Tints the ground without rights and the player's own regions, or every region in its own color, and draws lines at
 * their borders. The shapes are kept per chunk section and only built again when blocks or regions change.
 *
 * <p>The game's thread finds out what is needed and copies the blocks, a little in each tick. Another thread turns the
 * copies into shapes, and {@link FaceStore} keeps their faces on the graphics card.
 */
public final class AreaOverlay {
	/** Time per tick for preparing shapes. */
	private static final long BUDGET_NANOS = 2_000_000;
	/** So many shapes can wait for the other thread. More would only be outdated when their turn comes. */
	private static final int MAX_WAITING = 64;
	/** In chunks. */
	private static final int ALWAYS_VISIBLE = 2;
	/** Caves are only looked at this close, in chunks. Further away only the surface counts. */
	private static final int CAVE_RADIUS = 4;
	/** The same while the player is outside. */
	private static final int CAVE_RADIUS_OUTSIDE = 2;
	private static final int FULL_MERGE = 16;
	/** Larger faces would fade out unevenly. */
	private static final int FADING_MERGE = 4;
	/** Chunks further away than this get simple shapes. That is where 128 blocks end. */
	private static final int EXACT_RADIUS = 8;

	/** Everything has the same color, so the order does not matter and sorting would only cost time. */
	private static final RenderType TINT = RenderTypeAccessor.rightshand$create("rightshand_tint",
			((RenderTypeAccessor) (Object) RenderTypes.debugFilledBox()).rightshand$state());

	/** Everything the shapes depend on, apart from the blocks. */
	private record Source(ClientLevel level, RegionMap map, int version, PlayerIdentity player, Right right, int step, int merge, int colored, boolean global) {
		private boolean differsOnlyInVersion(Source other) {
			return this.equals(new Source(other.level, other.map, this.version, other.player, other.right, other.step, other.merge, other.colored, other.global));
		}
	}

	private static final class Built {
		private Source source;
		/** The last pass over all columns that needed this section. */
		private int pass;
		private RightsGrid grid;
		private boolean rough;
		private AreaMesh mesh = AreaMesh.EMPTY;
		/** Where the faces are in the {@link FaceStore}. */
		private int firstFace;
		private int faceCount;
		/** The number of the shape that is shown, so an older one cannot replace it. */
		private long shown;
	}

	private record Result(long key, Built built, long number, AreaMesh mesh) { }

	private record Column(int x, int z) {
		private int distance() {
			return this.x * this.x + this.z * this.z;
		}
	}

	private static final Long2ObjectOpenHashMap<Built> SECTIONS = new Long2ObjectOpenHashMap<>();
	private static final LongOpenHashSet CHANGED = new LongOpenHashSet();
	/** The sections with a shape, built again when it is null. */
	private static List<Built> shapes;
	/** The lowest and highest section with ground for each chunk, see {@link #surface}. */
	private static final Long2LongOpenHashMap SURFACES = new Long2LongOpenHashMap();
	private static final long NO_SURFACE = Long.MIN_VALUE;

	private static final ExecutorService BUILDER = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Rights Hand overlay");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY - 1);
		return thread;
	});
	private static final ConcurrentLinkedQueue<Result> RESULTS = new ConcurrentLinkedQueue<>();
	private static int waiting;
	private static long lastNumber;
	/** Everything on the graphics card is lost. */
	private static boolean lost;

	static {
		SURFACES.defaultReturnValue(NO_SURFACE);
	}

	/** The chunks around the player, closest first. */
	private static List<Column> columns = List.of();
	private static int radius = -1;
	private static BlockPos center = BlockPos.ZERO;
	private static ClientLevel level;
	private static Source source;
	/** The next column to look at. At the end nothing is left to do until something changes. */
	private static int next;
	private static int pass;
	private static int caveRadius;

	private AreaOverlay() { }

	public static RenderType tint() {
		return TINT;
	}

	public static void clear() {
		if (SECTIONS.isEmpty() && level == null) return;
		SECTIONS.clear();
		CHANGED.clear();
		SURFACES.clear();
		shapes = null;
		FaceStore.clear();
		level = null;
		source = null;
		restart();
	}

	/** The faces are gone and have to be drawn in another way from now on. */
	static void rebuildEverything() {
		lost = true;
	}

	/** Builds what is missing or outdated, closest first. */
	public static void tick(ClientLevel currentLevel, BlockPos player, RegionMap map, PlayerIdentity identity, ModConfig config) {
		if (level != currentLevel || lost) clear();
		lost = false;
		level = currentLevel;
		long end = System.nanoTime() + BUDGET_NANOS;
		takeResults(end);
		int distance = config.overlayRange;
		boolean moved = setRadius(distance == 0 ? Minecraft.getInstance().options.getEffectiveRenderDistance() + 1 : (distance + 15) / 16);
		BlockPos newCenter = new BlockPos(player.getX() >> 4, player.getY() >> 4, player.getZ() >> 4);
		if (moved || !newCenter.equals(center)) {
			center = newCenter;
			SECTIONS.long2ObjectEntrySet().removeIf(entry -> isTooFar(SectionPos.x(entry.getLongKey()), SectionPos.z(entry.getLongKey())) && release(entry.getValue()));
			SURFACES.keySet().removeIf((long key) -> isTooFar(SectionPos.x(key), SectionPos.z(key)));
			restart();
		}
		Source newSource = new Source(level, map, map.areaVersion(), identity, config.right, config.blocksBetweenChecks,
				distance == 0 ? FULL_MERGE : FADING_MERGE, config.coloredKinds(), config.showsGlobal());
		if (!newSource.equals(source)) {
			source = newSource;
			restart();
		}
		boolean outside = level.getBrightness(LightLayer.SKY, player.above()) > 0;
		int newCaveRadius = outside && !level.dimensionType().hasCeiling() ? CAVE_RADIUS_OUTSIDE : CAVE_RADIUS;
		if (caveRadius != newCaveRadius) {
			caveRadius = newCaveRadius;
			restart();
		}

		LongIterator changed = CHANGED.iterator();
		while (changed.hasNext()) {
			long key = changed.nextLong();
			if (SECTIONS.containsKey(key)) {
				build(key);
			} else if (!isTooFar(SectionPos.x(key), SectionPos.z(key))) {
				// A new chunk, or a block above everything that was there before
				if (!buildColumn(new Column(SectionPos.x(key) - center.getX(), SectionPos.z(key) - center.getZ()), end)) return;
			}
			changed.remove();
			if (isBusy(end)) return;
		}
		while (next < columns.size()) {
			if (!buildColumn(columns.get(next), end)) return;
			next++;
			if (next == columns.size()) SECTIONS.long2ObjectEntrySet().removeIf(entry -> isUnneeded(entry.getLongKey(), entry.getValue()) && release(entry.getValue()));
		}
	}

	private static boolean isBusy(long end) {
		return waiting >= MAX_WAITING || System.nanoTime() > end;
	}

	private static void restart() {
		next = 0;
		pass++;
	}

	private static boolean isUnneeded(long key, Built built) {
		if (built.pass == pass) return false;
		// Caves stay for a while, the player might just have looked outside
		return built.source != source || !isClose(SectionPos.x(key) - center.getX(), SectionPos.z(key) - center.getZ(), CAVE_RADIUS)
				|| Math.abs(SectionPos.y(key) - center.getY()) > CAVE_RADIUS;
	}

	/** @return false if the time was not enough */
	private static boolean buildColumn(Column column, long end) {
		int x = center.getX() + column.x;
		int z = center.getZ() + column.z;
		if (!isVisible(x, z)) return true;
		LevelChunk chunk = level.getChunk(x, z);

		int lowest = center.getY() - CAVE_RADIUS;
		int highest = center.getY() + CAVE_RADIUS;
		if (!level.dimensionType().hasCeiling()) {
			long surface = surface(chunk, x, z);
			lowest = (int) (surface >> 32);
			highest = (int) surface;
			if (isClose(column.x, column.z, caveRadius)) {
				lowest = Math.min(lowest, center.getY() - caveRadius);
				highest = Math.max(highest, center.getY() + caveRadius);
			}
		}

		int distance = Math.max(Math.abs(column.x), Math.abs(column.z));
		for (int y = Math.max(lowest, level.getMinSectionY()); y <= Math.min(highest, level.getMaxSectionY()); y++) {
			long key = SectionPos.asLong(x, y, z);
			Built built = SECTIONS.get(key);
			if (built != null) {
				built.pass = pass;
				if (isUpToDate(built, x, y, z) && built.rough == isRough(built, built.grid, distance)) continue;
			}
			build(key);
			if (isBusy(end)) return false;
		}
		return !isBusy(end);
	}

	/** The lowest and highest section with ground, the lowest one in the upper half. */
	private static long surface(LevelChunk chunk, int x, int z) {
		long key = SectionPos.asLong(x, 0, z);
		long known = SURFACES.get(key);
		if (known != NO_SURFACE) return known;
		int lowest = Integer.MAX_VALUE;
		int highest = Integer.MIN_VALUE;
		for (int i = 0; i < 256; i++) {
			int height = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, i & 15, i >> 4);
			lowest = Math.min(lowest, height);
			highest = Math.max(highest, height);
		}
		// Cliffs at the edge go down to the ground of the next chunk
		for (Direction side : Direction.Plane.HORIZONTAL) {
			if (!isLoaded(x + side.getStepX(), z + side.getStepZ())) continue;
			LevelChunk neighbor = level.getChunk(x + side.getStepX(), z + side.getStepZ());
			for (int i = 0; i < 16; i++) {
				int blockX = side.getStepX() == 0 ? i : side.getStepX() > 0 ? 0 : 15;
				int blockZ = side.getStepZ() == 0 ? i : side.getStepZ() > 0 ? 0 : 15;
				lowest = Math.min(lowest, neighbor.getHeight(Heightmap.Types.WORLD_SURFACE, blockX, blockZ) + 1);
			}
		}
		long surface = (long) (lowest >> 4) << 32 | (highest >> 4) & 0xFFFFFFFFL;
		SURFACES.put(key, surface);
		return surface;
	}

	/** Also notices when regions only changed somewhere else. */
	private static boolean isUpToDate(Built built, int x, int y, int z) {
		if (built.source == source) return true;
		if (!built.source.differsOnlyInVersion(source)
				|| source.map.changedSince(built.source.version, (x << 4) - 1, (y << 4) - 1, (z << 4) - 1, 18)) return false;
		built.source = source;
		return true;
	}

	/** Whether the simple shape is enough. Never where a border has to be drawn. */
	private static boolean isRough(Built old, RightsGrid grid, int distance) {
		// A little later on the way out, so walking back and forth changes nothing
		int radius = old != null && !old.rough ? EXACT_RADIUS + 1 : EXACT_RADIUS;
		return distance > radius && grid.isUniform();
	}

	private static void build(long key) {
		int x = SectionPos.x(key);
		int y = SectionPos.y(key);
		int z = SectionPos.z(key);
		BlockPos origin = new BlockPos(x << 4, y << 4, z << 4);
		RightsGrid grid = new RightsGrid(source.map, source.player, source.right, source.step, source.colored, source.global, origin.getX(), origin.getY(), origin.getZ());

		Built built = SECTIONS.get(key);
		boolean rough = isRough(built, grid, Math.max(Math.abs(x - center.getX()), Math.abs(z - center.getZ())));
		if (built == null) {
			built = new Built();
			built.pass = pass;
			SECTIONS.put(key, built);
		} else if (built.source != source && !CHANGED.contains(key) && built.source.merge == source.merge && built.rough == rough && built.grid.sameAs(grid)) {
			// Regions changed, but nothing that matters here
			built.source = source;
			return;
		}
		built.source = source;
		built.grid = grid;
		built.rough = rough;

		long number = ++lastNumber;
		BlockSnapshot blocks = grid.isEmpty() ? null : new BlockSnapshot(level, x, y, z);
		if (blocks == null || blocks.isEmpty()) {
			show(built, number, AreaMesh.EMPTY);
			return;
		}
		// The old shape stays until the new one is ready
		waiting++;
		Built target = built;
		int merge = source.merge;
		BUILDER.execute(() -> {
			AreaMesh mesh = AreaMesh.EMPTY;
			try {
				mesh = AreaMesh.build(blocks, origin, grid, merge, rough);
			} catch (RuntimeException e) {
				RightsHandClient.LOGGER.error("Could not build the overlay at {}", origin, e);
			} finally {
				RESULTS.add(new Result(key, target, number, mesh));
			}
		});
	}

	private static void takeResults(long end) {
		Result result;
		while (System.nanoTime() < end && (result = RESULTS.poll()) != null) {
			waiting--;
			if (SECTIONS.get(result.key) == result.built) show(result.built, result.number, result.mesh);
		}
	}

	private static void show(Built built, long number, AreaMesh mesh) {
		if (number < built.shown) return;
		built.shown = number;
		if (mesh.isEmpty() && built.mesh.isEmpty()) return;
		release(built);
		if (mesh.faces().length > 0 && FaceStore.isAvailable()) {
			try {
				built.firstFace = FaceStore.add(mesh.faces());
				built.faceCount = mesh.faces().length / 4;
				mesh = mesh.withoutFaces();
			} catch (RuntimeException e) {
				// For example not enough memory
				FaceStore.fail(e);
			}
		}
		built.mesh = mesh;
	}

	/** @return always true, for removing things from the list */
	private static boolean release(Built built) {
		if (built.faceCount > 0) FaceStore.remove(built.firstFace, built.faceCount);
		built.faceCount = 0;
		built.mesh = AreaMesh.EMPTY;
		shapes = null;
		return true;
	}

	private static boolean isClose(int x, int z, int radius) {
		return Math.abs(x) <= radius && Math.abs(z) <= radius;
	}

	private static boolean isTooFar(int x, int z) {
		return Math.abs(x - center.getX()) > radius || Math.abs(z - center.getZ()) > radius;
	}

	/** @return whether it changed */
	private static boolean setRadius(int newRadius) {
		newRadius = Math.min(newRadius, Corner.MAX_DISTANCE);
		if (radius == newRadius) return false;
		radius = newRadius;
		List<Column> all = new ArrayList<>();
		for (int x = -radius; x <= radius; x++) {
			for (int z = -radius; z <= radius; z++) all.add(new Column(x, z));
		}
		all.sort(Comparator.comparingInt(Column::distance));
		columns = all;
		return true;
	}

	/** A block changed, which can also uncover the blocks next to it. */
	public static void blockChanged(BlockPos position) {
		if (level == null) return;
		int x = position.getX();
		int y = position.getY();
		int z = position.getZ();
		SURFACES.remove(SectionPos.asLong(x >> 4, 0, z >> 4));
		CHANGED.add(SectionPos.asLong(x >> 4, y >> 4, z >> 4));
		for (int side = -1; side <= 1; side += 2) {
			SURFACES.remove(SectionPos.asLong(x + side >> 4, 0, z >> 4));
			SURFACES.remove(SectionPos.asLong(x >> 4, 0, z + side >> 4));
			CHANGED.add(SectionPos.asLong(x + side >> 4, y >> 4, z >> 4));
			CHANGED.add(SectionPos.asLong(x >> 4, y + side >> 4, z >> 4));
			CHANGED.add(SectionPos.asLong(x >> 4, y >> 4, z + side >> 4));
		}
	}

	public static void chunkLoaded(int chunkX, int chunkZ) {
		if (level == null) return;
		// The sides of the neighbors were built against nothing
		for (int x = -1; x <= 1; x++) {
			for (int z = -1; z <= 1; z++) {
				if (Math.abs(x) + Math.abs(z) > 1) continue;
				if (isVisible(chunkX + x, chunkZ + z)) changedColumn(chunkX + x, chunkZ + z);
			}
		}
	}

	/** The game does not draw chunks further away before all of their neighbors are there. Without waiting each would be built up to five times. */
	private static boolean isVisible(int chunkX, int chunkZ) {
		if (!isLoaded(chunkX, chunkZ)) return false;
		return isClose(chunkX - center.getX(), chunkZ - center.getZ(), ALWAYS_VISIBLE) || isLoaded(chunkX - 1, chunkZ) && isLoaded(chunkX + 1, chunkZ)
				&& isLoaded(chunkX, chunkZ - 1) && isLoaded(chunkX, chunkZ + 1);
	}

	/** {@link ClientLevel#hasChunk} always says yes. */
	private static boolean isLoaded(int chunkX, int chunkZ) {
		return level.getChunkSource().hasChunk(chunkX, chunkZ);
	}

	private static void changedColumn(int chunkX, int chunkZ) {
		SURFACES.remove(SectionPos.asLong(chunkX, 0, chunkZ));
		// Never exists, so the whole column is looked at
		CHANGED.add(SectionPos.asLong(chunkX, level.getMinSectionY() - 1, chunkZ));
		for (int y = level.getMinSectionY(); y <= level.getMaxSectionY(); y++) {
			long key = SectionPos.asLong(chunkX, y, chunkZ);
			if (SECTIONS.containsKey(key)) CHANGED.add(key);
		}
	}

	/** Number of faces and lines without rights, then of faces and lines of own regions, for tests. */
	public static int[] size() {
		int[] size = new int[4];
		for (Built built : SECTIONS.values()) {
			for (int i = 0; i < size.length; i++) size[i] += built.mesh.counts()[i];
		}
		return size;
	}

	/** Whether everything around the player is built, for tests. */
	public static boolean isFinished() {
		return level != null && next == columns.size() && CHANGED.isEmpty() && waiting == 0;
	}

	/** For small tasks that take too long for the game's thread. */
	static void inBackground(Runnable task) {
		BUILDER.execute(task);
	}

	public static void submit(PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, ModConfig config) {
		submitGround(poseStack, collector, camera, config);
		GridOverlay.submit(poseStack, collector, camera, config);
	}

	private static void submitGround(PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, ModConfig config) {
		if (level == null || lost || SECTIONS.isEmpty()) return;
		if (shapes == null) {
			shapes = new ArrayList<>();
			for (Built built : SECTIONS.values()) if (!built.mesh.isEmpty()) shapes.add(built);
		}
		if (shapes.isEmpty()) return;

		OverlayView view = new OverlayView(camera.pos, config.overlayRange, camera.fogData,
				level.getFluidState(BlockPos.containing(camera.pos)).isEmpty() ? AreaMesh.Layer.SURFACE : AreaMesh.Layer.SUBMERGED);
		boolean stored = FaceStore.isAvailable();
		List<AreaMesh> visible = new ArrayList<>();
		Visibility.update();
		FaceStore.beginFrame();
		for (Built built : shapes) {
			AreaMesh mesh = built.mesh;
			if (!camera.cullFrustum.isVisible(mesh.bounds()) || view.isGone(mesh) || !Visibility.isVisible(mesh.bounds())) continue;
			if (built.faceCount > 0) FaceStore.show(built.firstFace, built.faceCount);
			if (!stored || mesh.lines().length > 0) visible.add(mesh);
		}

		int deniedTint = config.tint(AreaMesh.DENIED);
		int ownTint = config.tint(AreaMesh.OWN);
		if (stored) {
			int kinds = (deniedTint > 0 ? AreaMesh.DENIED : 0) | (ownTint > 0 ? AreaMesh.OWN : 0);
			if (kinds != 0) {
				FaceStore.submit(poseStack, collector, camera.pos, view.layer(), camera.fogData, config.overlayRange,
						config.overlayColor, config.ownColor, deniedTint, ownTint, kinds);
			}
		} else {
			// Where both apply, missing rights are the more important information
			if (deniedTint > 0) view.submitFaces(poseStack, collector, TINT, visible, color(deniedTint, config.overlayColor), AreaMesh.DENIED, 0);
			if (ownTint > 0) view.submitFaces(poseStack, collector, TINT, visible, color(ownTint, config.ownColor), AreaMesh.OWN, deniedTint > 0 ? AreaMesh.DENIED : 0);
		}
		if (visible.isEmpty()) return;
		int deniedLine = config.line(AreaMesh.DENIED);
		int ownLine = config.line(AreaMesh.OWN);
		if (deniedLine > 0) view.submitLines(poseStack, collector, visible, color(deniedLine, config.overlayColor), AreaMesh.DENIED);
		if (ownLine > 0) view.submitLines(poseStack, collector, visible, color(ownLine, config.ownColor), AreaMesh.OWN);
	}

	static int color(int percent, int color) {
		return ARGB.color(Math.max(percent * 255 / 100, OverlayView.MIN_ALPHA), color);
	}
}
