package dev.rightshand.region;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * The regions of a world as seen from above, for maps. Never changes, so maps can ask from any thread.
 *
 * <p>Different heights can have different regions. The height with the most of them counts, because the smallest
 * region is usually what somebody looks for on a map. If several have the same number, it is the one closest to
 * {@link #GROUND}.
 */
public final class TopView {
	public static final int DENIED = RightsGrid.OTHER;
	public static final int OWN = RightsGrid.OWN;
	/** Rights are missing here, but not in one of the columns next to it. */
	public static final int DENIED_BORDER = 4;
	/** One of the player's regions ends here. */
	public static final int OWN_BORDER = 8;
	/** Above the other bits is the {@link RegionColor}, if each region has its own. */
	public static final int COLOR_SHIFT = 4;

	private static final int GROUND = 64;
	private static final int SIZE = 18;
	private static final int MAX_REGIONS = 64;

	private final RegionMap map;
	private final PlayerIdentity player;
	private final Right right;
	/** Where no region is. */
	private final boolean denied;
	private final long rules;

	/** @param marked the regions of the player, or every region that gets its own color */
	private record Column(boolean denied, long marked) { }

	private TopView(RegionMap map, PlayerIdentity player, Right right) {
		this.map = map;
		this.player = player;
		this.right = right;
		this.denied = map.rights(Set.of(), player, right) == Rights.DENIED;
		// Maps ask from several threads, so nothing may be added later
		for (Region region : map.regions()) if (region.type() == Region.Type.POLYGON) map.shape(region.id());
		long rules = right.ordinal() * 31L + (map.bypass() ? 1 : 0);
		for (Region region : map.regions()) if (region.isGlobal()) rules = rules * 1_000_003 + SeenRegions.look(region, null);
		this.rules = rules;
	}

	/** Notes what is in the map right now. The rest takes longer with many regions, and can happen in another thread. */
	public static Supplier<TopView> prepare(RegionMap map, PlayerIdentity player, Right right) {
		Supplier<RegionMap> copy = map.copyBorders();
		return () -> new TopView(copy.get(), player, right);
	}

	public static TopView of(Collection<RegionMap.ExactRegion> regions, boolean bypass, PlayerIdentity player, Right right) {
		RegionMap map = new RegionMap();
		map.update(regions, List.of(), bypass);
		return new TopView(map, player, right);
	}

	/** Changes when anything looks different inside of a square. Is the same after a restart. */
	public long look(int x, int z, int size) {
		List<Region> regions = this.touching(x - 1, z - 1, size + 2);
		long look = 0;
		// They come in no special order
		for (Region region : regions) {
			long one = SeenRegions.look(region, region.type() == Region.Type.POLYGON ? this.map.shape(region.id()).numbers() : null);
			one = one * 1_000_003 + region.id().hashCode();
			for (String id : region.parents()) one = one * 1_000_003 + this.parentLook(id);
			look += one * one | 1;
		}
		return look * 1_000_003 + this.rules;
	}

	private long parentLook(String id) {
		Region parent = this.map.region(id);
		return parent == null ? 0 : SeenRegions.look(parent, null);
	}

	/** Whether there can be anything to see inside of a square. @param global see {@link #chunk(int, int, int, boolean)} */
	public boolean hasAnything(int x, int z, int size, boolean global) {
		return global && this.denied || !this.touching(x, z, size).isEmpty();
	}

	/** The regions at a column at any height, the most important first, except for the global one. */
	public List<Region> at(int x, int z) {
		List<Region> regions = this.touching(x, z, 1);
		regions.removeIf(region -> region.type() == Region.Type.POLYGON && !this.map.shape(region.id()).contains(x, z));
		regions.sort(Region.IMPORTANT_FIRST);
		return regions;
	}

	private List<Region> touching(int x, int z, int size) {
		List<Region> regions = new ArrayList<>();
		this.map.regionsInColumns(x, z, size, regions);
		return regions;
	}

	public short[] chunk(int chunkX, int chunkZ) {
		return this.chunk(chunkX, chunkZ, 0, true);
	}

	/**
	 * @param colored which kinds of regions get their own color, or 0 to look for missing rights instead
	 * @param global  whether missing rights also count where no region is
	 * @return what is in each column of a chunk, sorted by z and then x, or null if there is nothing
	 */
	public short[] chunk(int chunkX, int chunkZ, int colored, boolean global) {
		int x = chunkX * 16 - 1;
		int z = chunkZ * 16 - 1;
		List<Region> regions = this.touching(x, z, SIZE);
		if (regions.isEmpty() && (!this.denied || !global || colored != 0)) return null;
		if (colored != 0) regions.sort(Region.IMPORTANT_FIRST);
		if (regions.size() > MAX_REGIONS) regions.subList(MAX_REGIONS, regions.size()).clear();
		long mine = 0;
		List<PolygonShape> shapes = new ArrayList<>();
		for (int i = 0; i < regions.size(); i++) {
			Region region = regions.get(i);
			if (this.map.belongsTo(region, this.player)) mine |= 1L << i;
			shapes.add(region.type() == Region.Type.POLYGON ? this.map.shape(region.id()).near(x, z, SIZE) : null);
		}

		long marked = colored == 0 ? mine : ((colored & OWN) != 0 ? mine : 0) | ((colored & DENIED) != 0 ? ~mine : 0);

		Map<Long, Column> known = new HashMap<>();
		Column[] columns = new Column[SIZE * SIZE];
		for (int dz = 0; dz < SIZE; dz++) {
			for (int dx = 0; dx < SIZE; dx++) {
				long here = 0;
				for (int i = 0; i < regions.size(); i++) {
					Region region = regions.get(i);
					if (x + dx < region.minX() || x + dx > region.maxX() || z + dz < region.minZ() || z + dz > region.maxZ()) continue;
					if (shapes.get(i) == null || shapes.get(i).contains(x + dx, z + dz)) here |= 1L << i;
				}
				Column column = known.get(here);
				if (column == null) {
					column = here == 0 && !global ? new Column(false, 0) : this.judge(regions, here, marked, colored != 0);
					known.put(here, column);
				}
				columns[dz * SIZE + dx] = column;
			}
		}

		short[] result = new short[256];
		boolean empty = true;
		for (int i = 0; i < result.length; i++) {
			int index = ((i >> 4) + 1) * SIZE + (i & 15) + 1;
			Column column = columns[index];
			long shown = column.marked;
			long ending = 0;
			boolean deniedBorder = false;
			for (int side : new int[] {1, -1, SIZE, -SIZE}) {
				Column other = columns[index + side];
				deniedBorder |= column.denied && !other.denied;
				ending |= shown & ~other.marked;
			}
			int kinds;
			if (colored == 0) {
				kinds = (column.denied ? DENIED : 0) | (shown != 0 ? OWN : 0) | (deniedBorder ? DENIED_BORDER : 0) | (ending != 0 ? OWN_BORDER : 0);
			} else {
				long one = Long.lowestOneBit(ending != 0 ? ending : shown);
				boolean own = (one & mine) != 0;
				kinds = one == 0 ? 0 : (own ? OWN : DENIED) | (ending == 0 ? 0 : own ? OWN_BORDER : DENIED_BORDER)
						| RegionColor.of(regions.get(Long.numberOfTrailingZeros(one)).id()) << COLOR_SHIFT;
			}
			result[i] = (short) kinds;
			empty &= kinds == 0;
		}
		return empty ? null : result;
	}

	private Column judge(List<Region> regions, long here, long marked, boolean colored) {
		TreeSet<Integer> heights = new TreeSet<>();
		for (int i = 0; i < regions.size(); i++) {
			if ((here >> i & 1) == 0) continue;
			heights.add(regions.get(i).minY());
			heights.add(regions.get(i).maxY() + 1);
		}
		long best = 0;
		long bestDistance = Long.MAX_VALUE;
		for (int height : heights) {
			long at = 0;
			long top = Integer.MAX_VALUE;
			for (int i = 0; i < regions.size(); i++) {
				if ((here >> i & 1) == 0 || regions.get(i).minY() > height || regions.get(i).maxY() < height) continue;
				at |= 1L << i;
				top = Math.min(top, regions.get(i).maxY());
			}
			Integer next = heights.higher(height);
			if (next != null) top = Math.min(top, next - 1L);
			long distance = Math.max(0, Math.max(height - (long) GROUND, GROUND - top));
			int more = Long.bitCount(at) - Long.bitCount(best);
			if (more > 0 || more == 0 && at != 0 && distance < bestDistance) {
				best = at;
				bestDistance = distance;
			}
		}
		if (colored) return new Column(false, best & marked);
		Set<String> ids = new LinkedHashSet<>();
		for (int i = 0; i < regions.size(); i++) if ((best >> i & 1) != 0) ids.add(regions.get(i).id());
		return new Column(this.map.rights(ids, this.player, this.right) == Rights.DENIED, best & marked);
	}
}
