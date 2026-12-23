package dev.rightshand.region;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Finds regions by place without looking at every one of them. The world is split into squares that know the regions
 * touching them. Very large regions would be in too many squares, so they are always looked at.
 */
final class RegionIndex {
	/** Squares of 128 x 128 blocks. */
	private static final int SHIFT = 7;
	private static final int MAX_SQUARES = 64;

	private final Map<Long, List<Region>> squares = new HashMap<>();
	private final List<Region> large = new ArrayList<>();

	void add(Region region) {
		if (region.isGlobal()) return;
		if (isLarge(region)) {
			this.large.add(region);
			return;
		}
		for (int x = region.minX() >> SHIFT; x <= region.maxX() >> SHIFT; x++) {
			for (int z = region.minZ() >> SHIFT; z <= region.maxZ() >> SHIFT; z++) {
				this.squares.computeIfAbsent(key(x, z), key -> new ArrayList<>(2)).add(region);
			}
		}
	}

	void remove(Region region) {
		if (region.isGlobal()) return;
		if (isLarge(region)) {
			this.large.removeIf(other -> other == region);
			return;
		}
		for (int x = region.minX() >> SHIFT; x <= region.maxX() >> SHIFT; x++) {
			for (int z = region.minZ() >> SHIFT; z <= region.maxZ() >> SHIFT; z++) {
				this.squares.computeIfPresent(key(x, z), (key, regions) -> {
					regions.removeIf(other -> other == region);
					return regions.isEmpty() ? null : regions;
				});
			}
		}
	}

	void clear() {
		this.squares.clear();
		this.large.clear();
	}

	/** The regions whose box contains the block. */
	List<Region> at(int x, int y, int z) {
		List<Region> found = new ArrayList<>(4);
		for (Region region : this.large) if (region.boundsContain(x, y, z)) found.add(region);
		List<Region> square = this.squares.get(key(x >> SHIFT, z >> SHIFT));
		if (square != null) for (Region region : square) if (region.boundsContain(x, y, z)) found.add(region);
		return found;
	}

	/** Adds every region that touches the cube, each of them once. */
	void touching(int x, int y, int z, int size, Collection<Region> target) {
		this.touching(x, z, size, target, region -> touches(region, x, z, size) && region.maxY() >= y && region.minY() < y + size);
	}

	/** Adds every region that touches the square at any height, each of them once. */
	void touching(int x, int z, int size, Collection<Region> target) {
		this.touching(x, z, size, target, region -> touches(region, x, z, size));
	}

	private void touching(int x, int z, int size, Collection<Region> target, Predicate<Region> touches) {
		for (Region region : this.large) if (touches.test(region)) target.add(region);
		int firstX = x >> SHIFT;
		int firstZ = z >> SHIFT;
		for (int squareX = firstX; squareX <= x + size - 1 >> SHIFT; squareX++) {
			for (int squareZ = firstZ; squareZ <= z + size - 1 >> SHIFT; squareZ++) {
				List<Region> square = this.squares.get(key(squareX, squareZ));
				if (square == null) continue;
				for (Region region : square) {
					boolean first = squareX == Math.max(firstX, region.minX() >> SHIFT) && squareZ == Math.max(firstZ, region.minZ() >> SHIFT);
					if (first && touches.test(region)) target.add(region);
				}
			}
		}
	}

	private static boolean touches(Region region, int x, int z, int size) {
		return region.maxX() >= x && region.minX() < x + size && region.maxZ() >= z && region.minZ() < z + size;
	}

	private static boolean isLarge(Region region) {
		long width = (region.maxX() >> SHIFT) - (long) (region.minX() >> SHIFT) + 1;
		long length = (region.maxZ() >> SHIFT) - (long) (region.minZ() >> SHIFT) + 1;
		return width > MAX_SQUARES || length > MAX_SQUARES || width * length > MAX_SQUARES;
	}

	private static long key(int x, int z) {
		return (long) x << 32 | z & 0xFFFFFFFFL;
	}
}
