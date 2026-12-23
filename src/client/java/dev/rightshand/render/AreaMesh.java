package dev.rightshand.render;

import dev.rightshand.region.RightsGrid;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The visible block faces in one chunk section where rights are missing or where the player owns a region, and the
 * borders on them.
 *
 * @param bounds null if there is nothing
 * @param faces  four {@link Corner}s per face, counterclockwise when looking at the front
 * @param lines  two {@link Corner}s per line
 * @param counts the number of faces and lines without rights, then of faces and lines of own regions
 */
record AreaMesh(AABB bounds, long[] faces, long[] lines, int[] counts) {
	static final int DENIED = RightsGrid.OTHER;
	static final int OWN = RightsGrid.OWN;

	/** Where a face lies. Only two of the three are drawn at once: "Improved Transparency" mixes up several see-through layers. */
	enum Layer {
		DRY,
		/** On top of water and lava, seen from above. */
		SURFACE,
		/** Inside of them, seen while diving. */
		SUBMERGED
	}

	private static final Direction[] DIRECTIONS = Direction.values();
	/** The tint lies this deep in water. Right at the surface the game cannot tell which of both is in front. */
	private static final float DEPTH = 0.3F;
	/** Ice would hide a tint inside of it, so there it lies on top. */
	private static final float HEIGHT = 0.05F;
	/** The surface of still water inside of its block. */
	private static final float STILL_WATER = 8 / 9F;
	/** Keeps the lines of two regions next to each other apart. */
	private static final float LINE_INSET = 0.07F;

	private static final long[] NOTHING = {};
	static final AreaMesh EMPTY = new AreaMesh(null, NOTHING, NOTHING, new int[4]);

	boolean isEmpty() {
		return this.bounds == null;
	}

	/** Once they are on the graphics card, nobody needs them here anymore. */
	AreaMesh withoutFaces() {
		return new AreaMesh(this.bounds, NOTHING, this.lines, this.counts);
	}

	/**
	 * Does not touch the game, so it can run on any thread.
	 *
	 * @param merge how many blocks one face can cover in each direction
	 * @param rough for far away: works with blocks of twice the size. Only without borders
	 */
	static AreaMesh build(BlockSnapshot blocks, BlockPos origin, RightsGrid grid, int merge, boolean rough) {
		Builder builder = new Builder(blocks, origin, grid, merge);
		if (rough) {
			new RoughCells(blocks, origin, builder).run();
		} else {
			builder.run();
		}
		return builder.finish();
	}

	private static final class Builder {
		private final BlockSnapshot blocks;
		private final BlockPos origin;
		private final RightsGrid grid;
		private final int merge;
		private final long section;
		private final LongArrayList quads = new LongArrayList();
		private final LongArrayList lines = new LongArrayList();
		private final int[] counts = new int[4];
		private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
		private final BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
		/** Whole faces of full blocks, by direction, depth, and the two other coordinates. See {@link Corner#code}. */
		private final short[][] faces = new short[6 * 16][];
		/** The same for the surface of still water, by height. */
		private final short[][] water = new short[16][];
		/** The kind of area at the current block. */
		private int kind;
		/** The color of its region, or 0. */
		private int color;

		private Builder(BlockSnapshot blocks, BlockPos origin, RightsGrid grid, int merge) {
			this.blocks = blocks;
			this.origin = origin;
			this.section = Corner.section(origin.getX() >> 4, origin.getY() >> 4, origin.getZ() >> 4);
			this.grid = grid;
			this.merge = merge;
		}

		private AreaMesh finish() {
			if (this.quads.isEmpty() && this.lines.isEmpty()) return EMPTY;
			return new AreaMesh(AABB.encapsulatingFullBlocks(this.origin, this.origin.offset(15, 15, 15)).inflate(0.5),
					this.quads.toLongArray(), this.lines.toLongArray(), this.counts);
		}

		private void run() {
			for (int y = 0; y < 16; y++) {
				for (int x = 0; x < 16; x++) {
					for (int z = 0; z < 16; z++) {
						BlockState state = this.blocks.at(x, y, z);
						if (state.isAir()) continue;
						this.position.set(this.origin.getX() + x, this.origin.getY() + y, this.origin.getZ() + z);
						this.look();
						if (this.kind == 0) continue;
						if (state.getBlock() instanceof HalfTransparentBlock) {
							this.addTranslucentBlock(state, x, y, z);
						} else if (state.isCollisionShapeFullBlock(this.blocks, this.position)) {
							this.addFullBlock(x, y, z);
						} else {
							this.addPartialBlock(state, x, y, z);
						}
					}
				}
			}
			for (int i = 0; i < this.faces.length; i++) {
				if (this.faces[i] != null) this.merge(DIRECTIONS[i / 16], i % 16, i % 16 + 1, this.faces[i], 1);
			}
			this.mergeWater();
		}

		private void look() {
			this.kind = this.grid.kinds(this.position.getX(), this.position.getY(), this.position.getZ());
			this.color = this.kind == 0 ? 0 : this.grid.color(this.position.getX(), this.position.getY(), this.position.getZ());
		}

		private void mergeWater() {
			for (int y = 0; y < 16; y++) {
				if (this.water[y] != null) this.merge(Direction.UP, y, y + STILL_WATER - DEPTH, this.water[y], 1);
			}
		}

		private void addFullBlock(int x, int y, int z) {
			for (Direction direction : DIRECTIONS) {
				if (this.isCovered(direction)) continue;
				Layer layer = this.layer(direction);
				int depth = pick(direction.getAxis(), x, y, z);
				int index = direction.ordinal() * 16 + depth;
				if (this.faces[index] == null) this.faces[index] = new short[256];
				this.faces[index][first(direction, x, y, z) * 16 + second(direction, x, y, z)] = this.code(layer);
				this.addBorders(direction, layer, x, y, z, x, y, z, x + 1, y + 1, z + 1);
			}
		}

		/** Ice and glass. */
		private void addTranslucentBlock(BlockState state, int x, int y, int z) {
			for (Direction direction : DIRECTIONS) {
				if (this.isCovered(direction)) continue;
				this.neighbor.setWithOffset(this.position, direction);
				if (this.neighborState().is(state.getBlock())) continue;
				Layer layer = this.layer(direction);
				float moveX = direction.getStepX() * HEIGHT;
				float moveY = direction.getStepY() * HEIGHT;
				float moveZ = direction.getStepZ() * HEIGHT;
				this.addQuad(direction, this.code(layer), x + moveX, y + moveY, z + moveZ, x + 1 + moveX, y + 1 + moveY, z + 1 + moveZ);
				this.addBorders(direction, layer, x, y, z, x, y, z, x + 1, y + 1, z + 1);
			}
		}

		private void addPartialBlock(BlockState state, int x, int y, int z) {
			FluidState fluid = state.getFluidState();
			if (!fluid.isEmpty()) this.addFluid(fluid, x, y, z);

			VoxelShape shape = state.getShape(this.blocks, this.position);
			if (!hidesGround(state, shape, this.blocks, this.position)) return;
			shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> {
				for (Direction direction : DIRECTIONS) {
					boolean outside = switch (direction) {
						case DOWN -> y0 <= 0;
						case UP -> y1 >= 1;
						case NORTH -> z0 <= 0;
						case SOUTH -> z1 >= 1;
						case WEST -> x0 <= 0;
						case EAST -> x1 >= 1;
					};
					if (outside && this.isCovered(direction)) continue;
					this.addFace(direction, fluid.isEmpty() ? this.layer(direction) : Layer.SUBMERGED, x, y, z, x + (float) x0, y + (float) y0, z + (float) z0, x + (float) x1, y + (float) y1, z + (float) z1);
				}
			});
		}

		private void addFluid(FluidState fluid, int x, int y, int z) {
			this.neighbor.setWithOffset(this.position, Direction.UP);
			if (!this.neighborState().getFluidState().isEmpty() || this.isCovered(Direction.UP)) return;
			float surface = y + fluid.getHeight(this.blocks, this.position);
			if (Math.abs(surface - y - STILL_WATER) < 0.001F) {
				if (this.water[y] == null) this.water[y] = new short[256];
				this.water[y][x * 16 + z] = this.code(Layer.SURFACE);
			} else {
				this.addQuad(Direction.UP, this.code(Layer.SURFACE), x, y, z, x + 1, Math.max(surface - DEPTH, y + 0.05F), z + 1);
			}
			this.addBorders(Direction.UP, Layer.SURFACE, x, y, z, x, y, z, x + 1, surface, z + 1);
		}

		private BlockState neighborState() {
			return this.blocks.at(this.neighbor.getX() - this.origin.getX(), this.neighbor.getY() - this.origin.getY(), this.neighbor.getZ() - this.origin.getZ());
		}

		private Layer layer(Direction direction) {
			this.neighbor.setWithOffset(this.position, direction);
			return this.neighborState().getFluidState().isEmpty() ? Layer.DRY : Layer.SUBMERGED;
		}

		/** Whether a full block hides this side of the current block. */
		private boolean isCovered(Direction direction) {
			this.neighbor.setWithOffset(this.position, direction);
			return this.neighborState().isCollisionShapeFullBlock(this.blocks, this.neighbor);
		}

		private void addFace(Direction direction, Layer layer, int x, int y, int z, float x0, float y0, float z0, float x1, float y1, float z1) {
			this.addQuad(direction, this.code(layer), x0, y0, z0, x1, y1, z1);
			this.addBorders(direction, layer, x, y, z, x0, y0, z0, x1, y1, z1);
		}

		/** The side of a box that faces the direction. */
		private void addQuad(Direction direction, int code, float x0, float y0, float z0, float x1, float y1, float z1) {
			long rest = this.section | Corner.code(code);
			long a;
			long b;
			long c;
			long d;
			switch (direction.getAxis()) {
				case Y -> {
					float y = direction == Direction.UP ? y1 : y0;
					a = Corner.position(x0, y, z0);
					b = Corner.position(x0, y, z1);
					c = Corner.position(x1, y, z1);
					d = Corner.position(x1, y, z0);
				}
				case Z -> {
					float z = direction == Direction.SOUTH ? z1 : z0;
					a = Corner.position(x0, y0, z);
					b = Corner.position(x0, y1, z);
					c = Corner.position(x1, y1, z);
					d = Corner.position(x1, y0, z);
				}
				default -> {
					float x = direction == Direction.EAST ? x1 : x0;
					a = Corner.position(x, y0, z0);
					b = Corner.position(x, y0, z1);
					c = Corner.position(x, y1, z1);
					d = Corner.position(x, y1, z0);
				}
			}
			boolean forward = direction == Direction.UP || direction == Direction.NORTH || direction == Direction.WEST;
			this.quads.add(a | rest);
			this.quads.add((forward ? b : d) | rest);
			this.quads.add(c | rest);
			this.quads.add((forward ? d : b) | rest);
			if ((code & DENIED) != 0) this.counts[0]++;
			if ((code & OWN) != 0) this.counts[2]++;
		}

		/** Draws a line on each edge of the face that touches a border. */
		private void addBorders(Direction face, Layer layer, int x, int y, int z, float x0, float y0, float z0, float x1, float y1, float z1) {
			for (Direction side : DIRECTIONS) {
				if (side.getAxis() == face.getAxis()) continue;
				boolean touches = switch (side) {
					case DOWN -> y0 <= y;
					case UP -> y1 >= y + 1;
					case NORTH -> z0 <= z;
					case SOUTH -> z1 >= z + 1;
					case WEST -> x0 <= x;
					case EAST -> x1 >= x + 1;
				};
				if (!touches) continue;
				int borders = this.grid.borders(this.position.getX(), this.position.getY(), this.position.getZ(),
						side.getStepX(), side.getStepY(), side.getStepZ());
				if (borders == 0) continue;
				int color = this.grid.borderColor(this.position.getX(), this.position.getY(), this.position.getZ(),
						side.getStepX(), side.getStepY(), side.getStepZ());
				for (int kind : new int[] {DENIED, OWN}) {
					if ((borders & kind) == 0) continue;
					float inset = kind == OWN || color != 0 ? LINE_INSET : 0;
					this.addLine(Corner.code(kind, layer, color), face, side, inset, new float[] {x0, y0, z0}, new float[] {x1, y1, z1});
				}
			}
		}

		/** The edge between two sides of the box from low to high, moved into the face by the inset. */
		private void addLine(int code, Direction face, Direction side, float inset, float[] low, float[] high) {
			for (Direction direction : new Direction[] {face, side}) {
				int axis = direction.getAxis().ordinal();
				float move = direction == side ? inset : 0;
				if (direction.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
					low[axis] = high[axis] -= move;
				} else {
					high[axis] = low[axis] += move;
				}
			}
			long rest = this.section | Corner.code(code);
			this.lines.add(Corner.position(low[0], low[1], low[2]) | rest);
			this.lines.add(Corner.position(high[0], high[1], high[2]) | rest);
			this.counts[(code & DENIED) != 0 ? 1 : 3]++;
		}

		/**
		 * Joins neighboring faces, so flat ground needs few of them.
		 *
		 * @param depth the lower end of the blocks along the axis of the direction, and top the higher one
		 * @param size  how many blocks one entry stands for in each direction
		 */
		private void merge(Direction direction, float depth, float top, short[] faces, int size) {
			int end = 16 / size;
			int most = Math.max(this.merge / size, 1);
			for (int a = 0; a < end; a++) {
				for (int b = 0; b < end; b++) {
					int value = faces[a * 16 + b];
					if (value == 0) continue;
					// Ranges that leave a gap cannot be joined
					int rangeA = value >> RoughCells.RANGES & 3;
					int rangeB = value >> RoughCells.RANGES + 2 & 3;
					int width = 1;
					while (width < (rangeB == 0 ? most : 1) && b + width < end && faces[a * 16 + b + width] == value) width++;
					int height = 1;
					while (height < (rangeA == 0 ? most : 1) && a + height < end && isRowFilled(faces, a + height, b, width, value)) height++;
					for (int i = a; i < a + height; i++) Arrays.fill(faces, i * 16 + b, i * 16 + b + width, (short) 0);

					int code = value & (1 << RoughCells.RANGES) - 1;
					float a0 = a * size + (rangeA == RoughCells.HIGH ? 1 : 0);
					float b0 = b * size + (rangeB == RoughCells.HIGH ? 1 : 0);
					float a1 = (a + height) * size - (rangeA == RoughCells.LOW ? 1 : 0);
					float b1 = (b + width) * size - (rangeB == RoughCells.LOW ? 1 : 0);
					switch (direction.getAxis()) {
						case X -> this.addQuad(direction, code, depth, a0, b0, top, a1, b1);
						case Y -> this.addQuad(direction, code, a0, depth, b0, a1, top, b1);
						case Z -> this.addQuad(direction, code, a0, b0, depth, a1, b1, top);
					}
				}
			}
		}

		private static boolean isRowFilled(short[] faces, int row, int start, int width, int value) {
			for (int i = start; i < start + width; i++) if (faces[row * 16 + i] != value) return false;
			return true;
		}

		private static int pick(Direction.Axis axis, int x, int y, int z) {
			return switch (axis) { case X -> x; case Y -> y; case Z -> z; };
		}

		private static int first(Direction direction, int x, int y, int z) {
			return direction.getAxis() == Direction.Axis.X ? y : x;
		}

		private static int second(Direction direction, int x, int y, int z) {
			return direction.getAxis() == Direction.Axis.Z ? y : z;
		}

		private short code(Layer layer) {
			return (short) Corner.code(this.kind, layer, this.color);
		}
	}

	private static boolean hidesGround(BlockState state, VoxelShape shape, BlockSnapshot blocks, BlockPos position) {
		if (shape.isEmpty()) return false;
		// Plants and torches stand on the ground and do not hide it, snow and carpets do
		AABB bounds = shape.bounds();
		boolean coversGround = bounds.minY <= 0 && bounds.minX <= 0 && bounds.minZ <= 0 && bounds.maxX >= 1 && bounds.maxZ >= 1;
		return coversGround || !state.getCollisionShape(blocks, position).isEmpty();
	}

	/**
	 * The simple version for far away: every 2 x 2 x 2 blocks become one box around what is solid in them. Slopes, trees
	 * and snow need only a fraction of the faces that way. Water stays exact, it is flat anyway.
	 */
	private static final class RoughCells {
		/** Which halves of a cell are filled along one axis. */
		private static final int LOW = 1;
		private static final int HIGH = 2;
		private static final int BOTH = LOW | HIGH;
		/** Faces note them after the 9 bits of {@link Corner#code}. */
		private static final int RANGES = 9;
		/** The 8 x 8 x 8 cells of the section and one more on each side. */
		private static final int SIZE = 10;

		private final BlockSnapshot blocks;
		private final BlockPos origin;
		private final Builder builder;
		/** The filled halves, two bits for each of x, y, z. */
		private final byte[] solid = new byte[SIZE * SIZE * SIZE];
		/** The halves with water, from bottom to top. */
		private final byte[] wet = new byte[SIZE * SIZE * SIZE];
		private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();

		private RoughCells(BlockSnapshot blocks, BlockPos origin, Builder builder) {
			this.blocks = blocks;
			this.origin = origin;
			this.builder = builder;
			builder.position.set(origin);
			builder.look();
		}

		private void run() {
			this.look(0, 0, 0, 16, 16, 16);
			this.look(-2, 0, 0, 0, 16, 16);
			this.look(16, 0, 0, 18, 16, 16);
			this.look(0, -2, 0, 16, 0, 16);
			this.look(0, 16, 0, 16, 18, 16);
			this.look(0, 0, -2, 16, 16, 0);
			this.look(0, 0, 16, 16, 16, 18);

			short code = this.builder.code(Layer.DRY);
			for (Direction direction : DIRECTIONS) {
				short[][] faces = new short[17][];
				for (int x = 0; x < 8; x++) {
					for (int y = 0; y < 8; y++) {
						for (int z = 0; z < 8; z++) this.addFace(direction, code, x, y, z, faces);
					}
				}
				for (int plane = 0; plane <= 16; plane++) {
					if (faces[plane] != null) this.builder.merge(direction, plane, plane, faces[plane], 2);
				}
			}
			this.addWater();
		}

		private void addFace(Direction direction, short code, int x, int y, int z, short[][] faces) {
			int box = this.solid[index(x, y, z)];
			if (box == 0) return;
			boolean positive = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE;
			int along = range(box, direction.getAxis());
			// The other two as in merge
			Direction.Axis first = direction.getAxis() == Direction.Axis.X ? Direction.Axis.Y : Direction.Axis.X;
			Direction.Axis second = direction.getAxis() == Direction.Axis.Z ? Direction.Axis.Y : Direction.Axis.Z;
			int rangeA = range(box, first);
			int rangeB = range(box, second);

			int open = index(x, y, z);
			boolean atEdge = (along & (positive ? HIGH : LOW)) != 0;
			if (atEdge) {
				open = index(x + direction.getStepX(), y + direction.getStepY(), z + direction.getStepZ());
				int next = this.solid[open];
				if ((range(next, direction.getAxis()) & (positive ? LOW : HIGH)) != 0 && (rangeA & ~range(next, first)) == 0
						&& (rangeB & ~range(next, second)) == 0) return;
			}
			// What lies under water is too far away to be seen
			int wet = this.wet[open];
			if (direction.getAxis() == Direction.Axis.Y) {
				if ((wet & (positive == atEdge ? LOW : HIGH)) != 0) return;
			} else if (first == Direction.Axis.Y) {
				rangeA &= ~wet;
			} else if (second == Direction.Axis.Y) {
				rangeB &= ~wet;
			}
			if (rangeA == 0 || rangeB == 0) return;

			int cell = Builder.pick(direction.getAxis(), x, y, z);
			int plane = cell * 2 + (positive ? atEdge ? 2 : 1 : atEdge ? 0 : 1);
			if (faces[plane] == null) faces[plane] = new short[256];
			int index = Builder.pick(first, x, y, z) * 16 + Builder.pick(second, x, y, z);
			faces[plane][index] = (short) (code | (rangeA == BOTH ? 0 : rangeA) << RANGES | (rangeB == BOTH ? 0 : rangeB) << RANGES + 2);
		}

		private static int range(int box, Direction.Axis axis) {
			return box >> axis.ordinal() * 2 & BOTH;
		}

		private void look(int x0, int y0, int z0, int x1, int y1, int z1) {
			for (int y = y0; y < y1; y++) {
				for (int x = x0; x < x1; x++) {
					for (int z = z0; z < z1; z++) {
						BlockState state = this.blocks.at(x, y, z);
						if (state.isAir()) continue;
						int index = index(x >> 1, y >> 1, z >> 1);
						int box = this.solid[index] | half(x) | half(y) << 2 | half(z) << 4;
						if (!state.getFluidState().isEmpty()) this.wet[index] |= (byte) half(y);
						if (box != this.solid[index] && this.isSolid(state, x, y, z)) this.solid[index] = (byte) box;
					}
				}
			}
		}

		private static int half(int block) {
			return (block & 1) == 0 ? LOW : HIGH;
		}

		private boolean isSolid(BlockState state, int x, int y, int z) {
			this.position.set(this.origin.getX() + x, this.origin.getY() + y, this.origin.getZ() + z);
			return state.isCollisionShapeFullBlock(this.blocks, this.position) || state.getBlock() instanceof HalfTransparentBlock
					|| hidesGround(state, state.getShape(this.blocks, this.position), this.blocks, this.position);
		}

		private void addWater() {
			for (int y = 0; y < 16; y++) {
				for (int x = 0; x < 16; x++) {
					for (int z = 0; z < 16; z++) {
						int index = index(x >> 1, y >> 1, z >> 1);
						if ((this.wet[index] & half(y)) == 0) continue;
						// At the shore a box can already lie over the water
						int block = half(x) | half(y) << 2 | half(z) << 4;
						if ((this.solid[index] & block) == block) continue;
						FluidState fluid = this.blocks.at(x, y, z).getFluidState();
						if (fluid.isEmpty()) continue;
						this.builder.position.set(this.origin.getX() + x, this.origin.getY() + y, this.origin.getZ() + z);
						this.builder.addFluid(fluid, x, y, z);
					}
				}
			}
			this.builder.mergeWater();
		}

		private static int index(int x, int y, int z) {
			return ((x + 1) * SIZE + y + 1) * SIZE + z + 1;
		}
	}
}
