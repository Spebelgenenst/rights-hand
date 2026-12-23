package dev.rightshand.region;

import java.util.Arrays;

/**
 * What is known about the outline of a polygon region. The server plugin tells the exact corners. Without it the server
 * only tells the surrounding box, but every question inside of that box tells whether this spot belongs to the region.
 * In between the closest answer counts, and without any answer the whole box. Height does not matter, polygon regions
 * have the same outline everywhere.
 */
final class PolygonShape {
	private static final int MAX_ANSWERS = 5_000;

	/** Three numbers per answer: x, z, and 1 if the spot is inside. */
	private int[] answers;
	private int size;
	/** Four numbers per side of the exact outline: x and z of the western and of the eastern end. Null if it is not known. */
	private final int[] sides;

	PolygonShape() {
		this(new int[0]);
	}

	/** @param stored what {@link #toArray} returned */
	PolygonShape(int[] stored) {
		this.answers = stored.clone();
		this.size = stored.length / 3 * 3;
		this.sides = null;
	}

	private PolygonShape(int[] answers, int[] sides) {
		this.answers = answers;
		this.sides = sides;
	}

	/** @param corners x and z of every corner */
	static PolygonShape exact(int[] corners) {
		int[] sides = new int[corners.length * 2];
		for (int i = 0; i < corners.length; i += 2) {
			int previous = i == 0 ? corners.length - 2 : i - 2;
			boolean east = corners[i] > corners[previous];
			System.arraycopy(corners, east ? previous : i, sides, i * 2, 2);
			System.arraycopy(corners, east ? i : previous, sides, i * 2 + 2, 2);
		}
		return new PolygonShape(new int[0], sides);
	}

	PolygonShape copy() {
		PolygonShape copy = new PolygonShape(this.toArray(), this.sides);
		copy.size = this.size;
		return copy;
	}

	boolean contains(int x, int z) {
		return this.sides != null ? isInside(this.sides, x, z) : contains(this.answers, this.size, x, z);
	}

	/** Only the answers that can be the closest one for a square, so looking at all its blocks stays cheap. */
	PolygonShape near(int minX, int minZ, int length) {
		if (this.sides != null) return this.sidesNear(minX, minX + length - 1);
		double half = (length - 1) / 2.0;
		double radius = Math.sqrt(2) * half;
		double closest = Double.MAX_VALUE;
		for (int i = 0; i < this.size; i += 3) closest = Math.min(closest, this.distance(i, minX + half, minZ + half));
		PolygonShape near = new PolygonShape();
		near.answers = new int[this.size];
		for (int i = 0; i < this.size; i += 3) {
			if (this.distance(i, minX + half, minZ + half) > closest + 2 * radius) continue;
			System.arraycopy(this.answers, i, near.answers, near.size, 3);
			near.size += 3;
		}
		return near;
	}

	private PolygonShape sidesNear(int minX, int maxX) {
		int[] near = new int[this.sides.length];
		int length = 0;
		for (int i = 0; i < this.sides.length; i += 4) {
			if (this.sides[i] > maxX || this.sides[i + 2] < minX) continue;
			System.arraycopy(this.sides, i, near, length, 4);
			length += 4;
		}
		return new PolygonShape(this.answers, Arrays.copyOf(near, length));
	}

	/** Counts the sides north of the block, the same way as WorldGuard. The sides themselves belong to the region. */
	private static boolean isInside(int[] sides, int x, int z) {
		boolean inside = false;
		for (int i = 0; i < sides.length; i += 4) {
			int x1 = sides[i];
			int z1 = sides[i + 1];
			int x2 = sides[i + 2];
			int z2 = sides[i + 3];
			if (x1 > x || x > x2) continue;
			if (x1 == x && z1 == z || x2 == x && z2 == z) return true;
			long side = ((long) z - z1) * ((long) x2 - x1) - ((long) z2 - z1) * ((long) x - x1);
			if (side == 0) {
				if (z1 <= z == z <= z2) return true;
			} else if (side < 0 && x1 != x) {
				inside = !inside;
			}
		}
		return inside;
	}

	private double distance(int index, double x, double z) {
		return Math.hypot(this.answers[index] - x, this.answers[index + 1] - z);
	}

	private static boolean contains(int[] answers, int size, int x, int z) {
		boolean inside = true;
		long closest = Long.MAX_VALUE;
		for (int i = 0; i < size; i += 3) {
			long dx = answers[i] - x;
			long dz = answers[i + 1] - z;
			long distance = dx * dx + dz * dz;
			if (distance > closest) continue;
			boolean answer = answers[i + 2] == 1;
			// Between two equally close answers rather show too much than too little
			inside = distance == closest ? inside || answer : answer;
			closest = distance;
		}
		return inside;
	}

	/** Whether the server once said the opposite about this very spot, so the region was changed since. */
	boolean contradicts(int x, int z, boolean inside) {
		int index = this.find(x, z);
		return index >= 0 && (this.answers[index + 2] == 1) != inside;
	}

	/** @return whether this was new */
	boolean learn(int x, int z, boolean inside) {
		int index = this.find(x, z);
		if (index >= 0) {
			boolean same = (this.answers[index + 2] == 1) == inside;
			this.answers[index + 2] = inside ? 1 : 0;
			return !same;
		}
		if (this.size >= MAX_ANSWERS * 3) return false;
		if (this.size == this.answers.length) this.answers = Arrays.copyOf(this.answers, Math.max(24, this.size * 2));
		this.answers[this.size++] = x;
		this.answers[this.size++] = z;
		this.answers[this.size++] = inside ? 1 : 0;
		return true;
	}

	private int find(int x, int z) {
		for (int i = 0; i < this.size; i += 3) if (this.answers[i] == x && this.answers[i + 1] == z) return i;
		return -1;
	}

	/** Everything that decides how it looks. */
	int[] numbers() {
		return this.sides != null ? this.sides : this.toArray();
	}

	int[] toArray() {
		return Arrays.copyOf(this.answers, this.size);
	}
}
