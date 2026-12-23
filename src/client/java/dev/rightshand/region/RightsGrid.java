package dev.rightshand.region;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Where rights are missing and which regions belong to the player, inside a cube of 16 blocks and one block around it.
 *
 * <p>The known borders cut the cube into a few boxes with the same regions everywhere, so rights are worked out
 * once per box instead of once per block. Polygons do not fill their box, so there it also depends on the column.
 * Places the server refuses to tell about are only known around the spots where it was asked, and have no border.
 */
public final class RightsGrid {
	private static final int SIZE = 18;
	private static final int MAX_REGIONS = 64;
	/** Shared by all the cubes without a border. */
	private static final byte[] SAME_EVERYWHERE = new byte[SIZE];
	private static final byte[] SAME_COLUMNS = new byte[SIZE * SIZE];

	private final RegionMap map;
	private final PlayerIdentity player;
	private final Right right;
	private final int[] origin;
	private final List<Region> regions = new ArrayList<>();
	/** For every coordinate along each axis the index of its box. */
	private final byte[][] slices = new byte[3][];
	private final int[] counts = new int[3];
	/** For every column which kind it is, and for every kind the regions that can be there. */
	private byte[] columns = SAME_COLUMNS;
	private final List<Long> kinds = new ArrayList<>();
	/** For every box and kind of column. */
	private final boolean[] denied;
	private final long[] own;
	/** Blocks where the server does not tell anything, or null if there are none. */
	private boolean[] secret;
	private final boolean empty;

	/** @param x the lowest block of the cube, the same for y and z */
	public RightsGrid(RegionMap map, PlayerIdentity player, Right right, int step, int x, int y, int z) {
		this.map = map;
		this.player = player;
		this.right = right;
		this.origin = new int[] {x - 1, y - 1, z - 1};

		map.regionsAround(x - 1, y - 1, z - 1, SIZE, this.regions);
		if (this.regions.size() > MAX_REGIONS) this.regions.subList(MAX_REGIONS, this.regions.size()).clear();

		for (int axis = 0; axis < 3; axis++) this.cut(axis);
		this.findColumns();
		int combinations = this.counts[0] * this.counts[1] * this.counts[2] * this.kinds.size();
		this.denied = new boolean[combinations];
		this.own = new long[combinations];
		this.judge();
		map.secretPlaces(this.origin, SIZE, step, (blockX, blockY, blockZ) -> {
			if (this.secret == null) this.secret = new boolean[SIZE * SIZE * SIZE];
			this.secret[this.index(blockX, blockY, blockZ)] = true;
		});

		boolean empty = this.secret == null;
		for (int i = 0; i < combinations; i++) empty &= !this.denied[i] && this.own[i] == 0;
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
		long mine = 0;
		for (int i = 0; i < this.regions.size(); i++) {
			if (this.map.belongsTo(this.regions.get(i), this.player)) mine |= 1L << i;
		}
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
						Set<String> ids = new LinkedHashSet<>();
						for (int i = 0; i < this.regions.size(); i++) if ((regions >> i & 1) != 0) ids.add(this.regions.get(i).id());
						int index = this.box(this.slices[0][x], this.slices[1][y], this.slices[2][z], kind);
						this.denied[index] = this.map.rights(ids, this.player, this.right) == Rights.DENIED;
						this.own[index] = regions & mine;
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

	/** Whether rights are missing nowhere and no region belongs to the player. */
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
				&& Arrays.equals(this.own, other.own) && Arrays.equals(this.secret, other.secret);
	}

	public boolean denied(int x, int y, int z) {
		return this.isSecret(x, y, z) || this.denied[this.boxAt(x, y, z)];
	}

	/** Whether the player is owner or member of a region here. */
	public boolean own(int x, int y, int z) {
		return this.own[this.boxAt(x, y, z)] != 0;
	}

	/** Whether a known border lies between a block without rights and its neighbor. */
	public boolean border(int x, int y, int z, int dx, int dy, int dz) {
		if (!this.denied(x, y, z) || this.denied(x + dx, y + dy, z + dz)) return false;
		return !this.isSecret(x, y, z) || this.boxAt(x, y, z) != this.boxAt(x + dx, y + dy, z + dz);
	}

	/** Whether one of the player's regions ends between a block and its neighbor. */
	public boolean ownBorder(int x, int y, int z, int dx, int dy, int dz) {
		return (this.own[this.boxAt(x, y, z)] & ~this.own[this.boxAt(x + dx, y + dy, z + dz)]) != 0;
	}

	/** Gets the blocks the server does not tell anything about. */
	interface SecretPlaces {
		void add(int x, int y, int z);
	}
}
