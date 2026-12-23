package dev.rightshand.region;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Where rights are missing and which regions belong to the player, inside a cube of 16 blocks and one block around it.
 * Or, if each region has its own color, just which regions there are.
 *
 * <p>The known borders cut the cube into a few boxes with the same regions everywhere, so rights are worked out
 * once per box instead of once per block. Polygons do not fill their box, so there it also depends on the column.
 * Places the server refuses to tell about are only known around the spots where it was asked, and have no border.
 */
public final class RightsGrid {
	/** Kinds of areas: rights are missing, or a region of somebody else if each region has its own color. */
	public static final int OTHER = 1;
	/** A region of the player. */
	public static final int OWN = 2;

	private static final int SIZE = 18;
	private static final int MAX_REGIONS = 64;
	/** Shared by all the cubes without a border. */
	private static final byte[] SAME_EVERYWHERE = new byte[SIZE];
	private static final byte[] SAME_COLUMNS = new byte[SIZE * SIZE];

	private final RegionMap map;
	private final PlayerIdentity player;
	private final Right right;
	/** Which kinds of regions get their own color, or 0 if colors only tell about rights. */
	private final int colored;
	private final boolean global;
	private final int[] origin;
	/** If each has its own color, the most important ones come first. */
	private final List<Region> regions = new ArrayList<>();
	/** The regions of the player, one bit for each. */
	private long mine;
	/** For every coordinate along each axis the index of its box. */
	private final byte[][] slices = new byte[3][];
	private final int[] counts = new int[3];
	/** For every column which kind it is, and for every kind the regions that can be there. */
	private byte[] columns = SAME_COLUMNS;
	private final List<Long> kinds = new ArrayList<>();
	/** For every box and kind of column. */
	private final boolean[] denied;
	/** The regions of the player, or every region that gets its own color. */
	private final long[] marked;
	/** Blocks where the server does not tell anything, or null if there are none. */
	private boolean[] secret;
	private final boolean empty;

	/** @param x the lowest block of the cube, the same for y and z */
	public RightsGrid(RegionMap map, PlayerIdentity player, Right right, int step, int x, int y, int z) {
		this(map, player, right, step, 0, true, x, y, z);
	}

	/**
	 * @param colored which kinds of regions get their own color, or 0 to look for missing rights instead
	 * @param global  whether missing rights also count where no region is
	 */
	public RightsGrid(RegionMap map, PlayerIdentity player, Right right, int step, int colored, boolean global, int x, int y, int z) {
		this.map = map;
		this.player = player;
		this.right = right;
		this.colored = colored;
		this.global = global;
		this.origin = new int[] {x - 1, y - 1, z - 1};

		map.regionsAround(x - 1, y - 1, z - 1, SIZE, this.regions);
		if (colored != 0) this.regions.sort(Region.IMPORTANT_FIRST);
		if (this.regions.size() > MAX_REGIONS) this.regions.subList(MAX_REGIONS, this.regions.size()).clear();

		for (int axis = 0; axis < 3; axis++) this.cut(axis);
		this.findColumns();
		int combinations = this.counts[0] * this.counts[1] * this.counts[2] * this.kinds.size();
		this.denied = new boolean[combinations];
		this.marked = new long[combinations];
		this.judge();
		if (colored == 0) map.secretPlaces(this.origin, SIZE, step, (blockX, blockY, blockZ) -> {
			if (this.secret == null) this.secret = new boolean[SIZE * SIZE * SIZE];
			this.secret[this.index(blockX, blockY, blockZ)] = true;
		});

		boolean empty = this.secret == null;
		for (int i = 0; i < combinations; i++) empty &= !this.denied[i] && this.marked[i] == 0;
		this.empty = empty;
	}

	private void cut(int axis) {
		TreeSet<Integer> cuts = new TreeSet<>();
		for (Region region : this.regions) {
			cuts.add(switch (axis) { case 0 -> region.minX(); case 1 -> region.minY(); default -> region.minZ(); });
			cuts.add(1 + switch (axis) { case 0 -> region.maxX(); case 1 -> region.maxY(); default -> region.maxZ(); });
		}
		int index = 0;
		byte[] slices = new byte[SIZE];
		for (int i = 0; i < SIZE; i++) {
			if (i > 0 && cuts.contains(this.origin[axis] + i)) index++;
			slices[i] = (byte) index;
		}
		this.slices[axis] = index == 0 ? SAME_EVERYWHERE : slices;
		this.counts[axis] = index + 1;
	}

	private void findColumns() {
		List<PolygonShape> shapes = new ArrayList<>();
		boolean polygons = false;
		for (Region region : this.regions) {
			PolygonShape shape = region.type() == Region.Type.POLYGON ? this.map.shape(region.id()).near(this.origin[0], this.origin[2], SIZE) : null;
			shapes.add(shape);
			polygons |= shape != null;
		}
		if (!polygons) {
			this.kinds.add(-1L);
			return;
		}
		this.columns = new byte[SIZE * SIZE];
		for (int x = 0; x < SIZE; x++) {
			for (int z = 0; z < SIZE; z++) {
				long kind = -1;
				for (int i = 0; i < shapes.size(); i++) {
					PolygonShape shape = shapes.get(i);
					if (shape != null && !shape.contains(this.origin[0] + x, this.origin[2] + z)) kind &= ~(1L << i);
				}
				int index = this.kinds.indexOf(kind);
				// More different kinds than this only with dozens of overlapping polygons
				if (index < 0 && this.kinds.size() < Byte.MAX_VALUE) {
					index = this.kinds.size();
					this.kinds.add(kind);
				}
				this.columns[x * SIZE + z] = (byte) Math.max(index, 0);
			}
		}
	}

	private void judge() {
		for (int i = 0; i < this.regions.size(); i++) {
			if (this.map.belongsTo(this.regions.get(i), this.player)) this.mine |= 1L << i;
		}
		long marked = this.colored == 0 ? this.mine : ((this.colored & OWN) != 0 ? this.mine : 0) | ((this.colored & OTHER) != 0 ? ~this.mine : 0);
		for (int x = 0; x < SIZE; x++) {
			if (x > 0 && this.slices[0][x] == this.slices[0][x - 1]) continue;
			for (int y = 0; y < SIZE; y++) {
				if (y > 0 && this.slices[1][y] == this.slices[1][y - 1]) continue;
				for (int z = 0; z < SIZE; z++) {
					if (z > 0 && this.slices[2][z] == this.slices[2][z - 1]) continue;
					long here = 0;
					for (int i = 0; i < this.regions.size(); i++) {
						if (this.regions.get(i).boundsContain(this.origin[0] + x, this.origin[1] + y, this.origin[2] + z)) here |= 1L << i;
					}
					for (int kind = 0; kind < this.kinds.size(); kind++) {
						long regions = here & this.kinds.get(kind);
						int index = this.box(this.slices[0][x], this.slices[1][y], this.slices[2][z], kind);
						this.marked[index] = regions & marked;
						if (this.colored != 0 || regions == 0 && !this.global) continue;
						Set<String> ids = new LinkedHashSet<>();
						for (int i = 0; i < this.regions.size(); i++) if ((regions >> i & 1) != 0) ids.add(this.regions.get(i).id());
						this.denied[index] = this.map.rights(ids, this.player, this.right) == Rights.DENIED;
					}
				}
			}
		}
	}

	private int box(int x, int y, int z, int kind) {
		return ((x * this.counts[1] + y) * this.counts[2] + z) * this.kinds.size() + kind;
	}

	private int boxAt(int x, int y, int z) {
		int column = (x - this.origin[0]) * SIZE + z - this.origin[2];
		return this.box(this.slices[0][x - this.origin[0]], this.slices[1][y - this.origin[1]], this.slices[2][z - this.origin[2]], this.columns[column]);
	}

	private int index(int x, int y, int z) {
		return ((x - this.origin[0]) * SIZE + y - this.origin[1]) * SIZE + z - this.origin[2];
	}

	private boolean isSecret(int x, int y, int z) {
		return this.secret != null && this.secret[this.index(x, y, z)];
	}

	/** Whether there is nothing to show. */
	public boolean isEmpty() {
		return this.empty;
	}

	/** Whether every block here has the same rights, so there is no border either. */
	public boolean isUniform() {
		return this.secret == null && this.denied.length == 1;
	}

	/** Whether everything looks the same as in another grid at the same place. */
	public boolean sameAs(RightsGrid other) {
		if (this.empty && other.empty) return true;
		return Arrays.deepEquals(this.slices, other.slices) && Arrays.equals(this.columns, other.columns) && Arrays.equals(this.denied, other.denied)
				&& Arrays.equals(this.marked, other.marked) && Arrays.equals(this.secret, other.secret) && this.sameColors(other);
	}

	private boolean sameColors(RightsGrid other) {
		if (this.colored == 0 && other.colored == 0) return true;
		if (this.colored != other.colored || this.mine != other.mine || this.regions.size() != other.regions.size()) return false;
		for (int i = 0; i < this.regions.size(); i++) if (!this.regions.get(i).id().equals(other.regions.get(i).id())) return false;
		return true;
	}

	/** What to show at a block, {@link #OTHER} and {@link #OWN}. Both at once only if colors tell about rights. */
	public int kinds(int x, int y, int z) {
		if (this.colored == 0) return (this.denied(x, y, z) ? OTHER : 0) | (this.own(x, y, z) ? OWN : 0);
		return this.kind(this.marked[this.boxAt(x, y, z)]);
	}

	/** The {@link RegionColor} of a block, 0 if colors only tell about rights. */
	public int color(int x, int y, int z) {
		return this.color(this.marked[this.boxAt(x, y, z)]);
	}

	/** Whose border lies between a block and its neighbor, like {@link #kinds}. */
	public int borders(int x, int y, int z, int dx, int dy, int dz) {
		if (this.colored == 0) return (this.border(x, y, z, dx, dy, dz) ? OTHER : 0) | (this.ownBorder(x, y, z, dx, dy, dz) ? OWN : 0);
		return this.kind(this.ending(x, y, z, dx, dy, dz));
	}

	/** The {@link RegionColor} of that border, 0 if colors only tell about rights. */
	public int borderColor(int x, int y, int z, int dx, int dy, int dz) {
		return this.color(this.ending(x, y, z, dx, dy, dz));
	}

	/** The kind of the most important of these regions. */
	private int kind(long regions) {
		return regions == 0 ? 0 : (Long.lowestOneBit(regions) & this.mine) != 0 ? OWN : OTHER;
	}

	private int color(long regions) {
		return this.colored == 0 || regions == 0 ? 0 : RegionColor.of(this.regions.get(Long.numberOfTrailingZeros(regions)).id());
	}

	/** The marked regions that end between a block and its neighbor. */
	private long ending(int x, int y, int z, int dx, int dy, int dz) {
		return this.marked[this.boxAt(x, y, z)] & ~this.marked[this.boxAt(x + dx, y + dy, z + dz)];
	}

	public boolean denied(int x, int y, int z) {
		return this.isSecret(x, y, z) || this.denied[this.boxAt(x, y, z)];
	}

	/** Whether the player is owner or member of a region here. */
	public boolean own(int x, int y, int z) {
		return (this.marked[this.boxAt(x, y, z)] & this.mine) != 0;
	}

	/** Whether a known border lies between a block without rights and its neighbor. */
	public boolean border(int x, int y, int z, int dx, int dy, int dz) {
		if (!this.denied(x, y, z) || this.denied(x + dx, y + dy, z + dz)) return false;
		return !this.isSecret(x, y, z) || this.boxAt(x, y, z) != this.boxAt(x + dx, y + dy, z + dz);
	}

	/** Whether one of the player's regions ends between a block and its neighbor. */
	public boolean ownBorder(int x, int y, int z, int dx, int dy, int dz) {
		return (this.ending(x, y, z, dx, dy, dz) & this.mine) != 0;
	}

	/** Gets the blocks the server does not tell anything about. */
	interface SecretPlaces {
		void add(int x, int y, int z);
	}
}
