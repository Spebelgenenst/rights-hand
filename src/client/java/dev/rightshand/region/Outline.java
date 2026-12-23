package dev.rightshand.region;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.stream.IntStream;

/**
 * The walls and the ground of a region. The ground is exact, slanted walls of polygons go straight instead of around each block.
 *
 * @param walls  every side of the region seen from above
 * @param floors rectangles that cover it seen from above, the same for the ceiling
 */
public record Outline(List<Wall> walls, List<Floor> floors) {
	/** Larger polygons are shown as the box around them. */
	private static final long MAX_COLUMNS = 1 << 22;
	private static final int PATCH = 16;
	/** How far a straight wall may be away from the corners of the blocks. The steps of a slanted side reach up to the diagonal of a block. */
	private static final double TOLERANCE = 1.42;

	/** From one corner of a block to another. */
	public record Wall(int fromX, int fromZ, int toX, int toZ) { }

	/** The end is not part of it anymore. */
	public record Floor(int minX, int minZ, int maxX, int maxZ) { }

	/** @param shape the outline of a polygon, otherwise null */
	static Outline of(Region region, PolygonShape shape) {
		int minX = region.minX();
		int minZ = region.minZ();
		int maxX = region.maxX() + 1;
		int maxZ = region.maxZ() + 1;
		long columns = (long) (maxX - minX) * (maxZ - minZ);
		if (shape == null || columns > MAX_COLUMNS) {
			return new Outline(walls(new int[] {minX, minZ, maxX, minZ, maxX, maxZ, minX, maxZ}), List.of(new Floor(minX, minZ, maxX, maxZ)));
		}
		boolean[][] inside = columns(shape, minX, minZ, maxX - minX, maxZ - minZ);
		List<Wall> walls = new ArrayList<>();
		for (int[] loop : loops(inside, minX, minZ)) walls.addAll(walls(straightened(loop)));
		return new Outline(List.copyOf(walls), floors(inside, minX, minZ));
	}

	private static List<Wall> walls(int[] loop) {
		List<Wall> walls = new ArrayList<>();
		for (int i = 0; i < loop.length; i += 2) {
			int next = (i + 2) % loop.length;
			walls.add(new Wall(loop[i], loop[i + 1], loop[next], loop[next + 1]));
		}
		return List.copyOf(walls);
	}

	/** @return for each x and z whether it belongs to the region, with a column more on every side */
	private static boolean[][] columns(PolygonShape shape, int minX, int minZ, int width, int length) {
		boolean[][] inside = new boolean[width + 2][length + 2];
		for (int patchX = 0; patchX < width; patchX += PATCH) {
			for (int patchZ = 0; patchZ < length; patchZ += PATCH) {
				PolygonShape near = shape.near(minX + patchX, minZ + patchZ, PATCH);
				for (int x = patchX; x < Math.min(patchX + PATCH, width); x++) {
					for (int z = patchZ; z < Math.min(patchZ + PATCH, length); z++) inside[x + 1][z + 1] = near.contains(minX + x, minZ + z);
				}
			}
		}
		return inside;
	}

	/**
	 * Walks along all sides, with the region always on the right.
	 *
	 * @return x and z of every corner, for the outside and each hole or separate part
	 */
	static List<int[]> loops(boolean[][] inside, int minX, int minZ) {
		int width = inside.length;
		int length = inside[0].length;
		// Directions are east, south, west and north. One bit for each side that starts at the corner to the north west of a cell
		byte[][] sides = new byte[width][length];
		for (int x = 1; x < width; x++) {
			for (int z = 1; z < length; z++) {
				if (inside[x][z] && !inside[x][z - 1]) sides[x][z] |= 1;
				if (inside[x - 1][z] && !inside[x][z]) sides[x][z] |= 2;
				if (!inside[x][z] && inside[x][z - 1]) sides[x + 1][z] |= 4;
				if (!inside[x - 1][z] && inside[x][z]) sides[x][z + 1] |= 8;
			}
		}
		List<int[]> loops = new ArrayList<>();
		for (int startX = 1; startX < width; startX++) {
			for (int startZ = 1; startZ < length; startZ++) {
				// Every loop goes east somewhere, and has a corner there
				while ((sides[startX][startZ] & 1) != 0 && !(inside[startX - 1][startZ] && !inside[startX - 1][startZ - 1])) {
					IntStream.Builder loop = IntStream.builder();
					int x = startX;
					int z = startZ;
					int before = -1;
					int direction = 0;
					do {
						if (direction != before) loop.add(minX + x - 1).add(minZ + z - 1);
						before = direction;
						sides[x][z] &= (byte) ~(1 << direction);
						x += direction == 0 ? 1 : direction == 2 ? -1 : 0;
						z += direction == 1 ? 1 : direction == 3 ? -1 : 0;
						// Where two blocks only touch at a corner, turning right first keeps them apart
						for (int turn : new int[] {1, 0, 3}) {
							if ((sides[x][z] & 1 << (before + turn & 3)) == 0) continue;
							direction = before + turn & 3;
							break;
						}
					} while (x != startX || z != startZ || (sides[x][z] & 1 << direction) != 0 && direction != 0);
					loops.add(loop.build().toArray());
				}
			}
		}
		return loops;
	}

	/** Leaves out corners that are close to the line between others. */
	private static int[] straightened(int[] loop) {
		int count = loop.length / 2;
		// Two corners that stay in any case: the most distant ones
		int first = farthest(loop, 0);
		int second = farthest(loop, first);
		boolean[] keep = new boolean[count];
		keep[first] = true;
		keep[second] = true;
		straighten(loop, first, second, keep);
		straighten(loop, second, first, keep);
		IntStream.Builder result = IntStream.builder();
		for (int i = 0; i < count; i++) if (keep[i]) result.add(loop[i * 2]).add(loop[i * 2 + 1]);
		int[] straight = result.build().toArray();
		// Narrow regions would become too narrow
		return Math.abs(area(straight) - area(loop)) > Math.abs(area(loop)) / 10 ? loop : straight;
	}

	private static int farthest(int[] loop, int from) {
		int best = from;
		double distance = -1;
		for (int i = 0; i < loop.length / 2; i++) {
			double now = Math.hypot(loop[i * 2] - loop[from * 2], loop[i * 2 + 1] - loop[from * 2 + 1]);
			if (now <= distance) continue;
			distance = now;
			best = i;
		}
		return best;
	}

	/** Keeps the corner that is farthest away from the line, and then looks at both parts, until all are close enough. */
	private static void straighten(int[] loop, int first, int last, boolean[] keep) {
		int count = loop.length / 2;
		Deque<int[]> open = new ArrayDeque<>();
		open.push(new int[] {first, last});
		while (!open.isEmpty()) {
			int[] part = open.pop();
			int start = part[0];
			int end = part[1];
			int x = loop[start * 2];
			int z = loop[start * 2 + 1];
			double alongX = loop[end * 2] - x;
			double alongZ = loop[end * 2 + 1] - z;
			double length = Math.hypot(alongX, alongZ);
			double most = TOLERANCE;
			int best = -1;
			for (int i = (start + 1) % count; i != end; i = (i + 1) % count) {
				double toX = loop[i * 2] - x;
				double toZ = loop[i * 2 + 1] - z;
				double share = Math.clamp((toX * alongX + toZ * alongZ) / (length * length), 0, 1);
				double distance = Math.hypot(toX - share * alongX, toZ - share * alongZ);
				if (distance <= most) continue;
				most = distance;
				best = i;
			}
			if (best < 0) continue;
			keep[best] = true;
			open.push(new int[] {start, best});
			open.push(new int[] {best, end});
		}
	}

	/** Twice the area inside. */
	static long area(int[] loop) {
		long area = 0;
		for (int i = 0; i < loop.length; i += 2) {
			int next = (i + 2) % loop.length;
			area += (long) loop[i] * loop[next + 1] - (long) loop[next] * loop[i + 1];
		}
		return area;
	}

	/** One rectangle per run in each row, neighbors with the same ends become one. */
	private static List<Floor> floors(boolean[][] inside, int minX, int minZ) {
		List<Floor> done = new ArrayList<>();
		List<Floor> open = new ArrayList<>();
		for (int row = 1; row < inside.length; row++) {
			List<Floor> next = new ArrayList<>();
			for (int i = 1; i < inside[row].length; i++) {
				if (!inside[row][i] || inside[row][i - 1]) continue;
				int end = i;
				while (inside[row][end]) end++;
				int from = minZ + i - 1;
				int to = minZ + end - 1;
				int x = minX + row - 1;
				Floor before = null;
				for (Floor floor : open) if (floor.minZ == from && floor.maxZ == to) before = floor;
				if (before != null) open.remove(before);
				next.add(new Floor(before == null ? x : before.minX, from, x + 1, to));
			}
			done.addAll(open);
			open = next;
		}
		done.addAll(open);
		return List.copyOf(done);
	}

	/** The middle of the region seen from above, or the closest place to it that is part of the region. Twice x and z. */
	public int[] center() {
		long minX = Long.MAX_VALUE;
		long minZ = Long.MAX_VALUE;
		long maxX = Long.MIN_VALUE;
		long maxZ = Long.MIN_VALUE;
		for (Floor floor : this.floors) {
			minX = Math.min(minX, floor.minX);
			minZ = Math.min(minZ, floor.minZ);
			maxX = Math.max(maxX, floor.maxX);
			maxZ = Math.max(maxZ, floor.maxZ);
		}
		long x = minX + maxX;
		long z = minZ + maxZ;
		long bestX = x;
		long bestZ = z;
		double best = Double.MAX_VALUE;
		for (Floor floor : this.floors) {
			long closestX = Math.clamp(x, floor.minX * 2L + 1, floor.maxX * 2L - 1);
			long closestZ = Math.clamp(z, floor.minZ * 2L + 1, floor.maxZ * 2L - 1);
			double distance = Math.hypot(closestX - x, closestZ - z);
			if (distance >= best) continue;
			best = distance;
			bestX = closestX;
			bestZ = closestZ;
		}
		return new int[] {(int) bestX, (int) bestZ};
	}
}
