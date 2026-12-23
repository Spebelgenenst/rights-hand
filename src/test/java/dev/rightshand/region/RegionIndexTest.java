package dev.rightshand.region;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RegionIndexTest {
	private static final PlayerIdentity ME = PlayerIdentity.of("Me", "00000000-0000-0000-0000-000000000001", List.of());

	private static Region region(String id, int x, int y, int z, int width, int height, int length, String... parents) {
		return new Region(id, Region.Type.CUBOID, 0, List.of(parents), Map.of(), Domain.EMPTY, Domain.EMPTY,
				x, y, z, x + width - 1, y + height - 1, z + length - 1);
	}

	private static Region global() {
		return new Region(Region.GLOBAL_ID, Region.Type.GLOBAL, 0, List.of(), Map.of(), Domain.EMPTY, Domain.EMPTY, 0, 0, 0, 0, 0, 0);
	}

	/** Same answers as looking at every region, also after some are gone. */
	@Test
	void findsTheSameAsLookingAtAll() {
		Random random = new Random(3);
		RegionIndex index = new RegionIndex();
		List<Region> all = new ArrayList<>();
		for (int i = 0; i < 400; i++) {
			// Some of them much larger than a square, some larger than all squares together
			int size = i % 10 == 0 ? 5_000 : i % 3 == 0 ? 400 : 30;
			Region region = region("r" + i, random.nextInt(2_000) - 1_000, random.nextInt(100) - 50, random.nextInt(2_000) - 1_000,
					1 + random.nextInt(size), 1 + random.nextInt(60), 1 + random.nextInt(size));
			all.add(region);
			index.add(region);
		}
		Region world = region("world", -30_000_000, -2048, -30_000_000, 60_000_000, 4096, 60_000_000);
		all.add(world);
		index.add(world);
		for (int round = 0; round < 2; round++) {
			for (int i = 0; i < 3_000; i++) {
				int x = random.nextInt(2_400) - 1_200;
				int y = random.nextInt(140) - 70;
				int z = random.nextInt(2_400) - 1_200;
				Set<Region> expected = new HashSet<>(all);
				expected.removeIf(region -> !region.boundsContain(x, y, z));
				List<Region> found = index.at(x, y, z);
				assertEquals(expected, new HashSet<>(found));
				assertEquals(expected.size(), found.size(), "each only once");

				Set<Region> expectedAround = new HashSet<>(all);
				expectedAround.removeIf(region -> region.maxX() < x || region.minX() > x + 17 || region.maxY() < y || region.minY() > y + 17
						|| region.maxZ() < z || region.minZ() > z + 17);
				List<Region> around = new ArrayList<>();
				index.touching(x, y, z, 18, around);
				assertEquals(expectedAround, new HashSet<>(around));
				assertEquals(expectedAround.size(), around.size(), "each only once");
			}
			for (int i = 0; i < all.size(); i += 2) index.remove(all.get(i));
			List<Region> rest = new ArrayList<>();
			for (int i = 1; i < all.size(); i += 2) rest.add(all.get(i));
			all = rest;
		}
	}

	/** Every place that looks different afterwards has to be reported, or the overlay would keep showing the old one. */
	@Test
	void everyChangeIsReported() {
		for (int seed = 0; seed < 20; seed++) this.everyChangeIsReported(new Random(seed));
	}

	private void everyChangeIsReported(Random random) {
		RegionMap map = new RegionMap();
		map.put(global(), 0);
		int quiet = 0;
		for (int step = 0; step < 300; step++) {
			int version = map.areaVersion();
			int[][] cubes = new int[12][];
			RightsGrid[] before = new RightsGrid[cubes.length];
			for (int i = 0; i < cubes.length; i++) {
				cubes[i] = new int[] {random.nextInt(14) * 16 - 112, random.nextInt(4) * 16 - 32, random.nextInt(14) * 16 - 112};
				before[i] = new RightsGrid(map, ME, Right.BUILD, 4, cubes[i][0], cubes[i][1], cubes[i][2]);
			}

			int x = random.nextInt(200) - 100;
			int y = random.nextInt(60) - 30;
			int z = random.nextInt(200) - 100;
			String id = "r" + random.nextInt(12);
			switch (random.nextInt(8)) {
				case 0, 1 -> map.put(region(id, x, y, z, 1 + random.nextInt(60), 1 + random.nextInt(40), 1 + random.nextInt(60)), step);
				case 2 -> {
					Region box = region(id, x, y, z, 40, 40, 40);
					map.put(new Region(id, Region.Type.POLYGON, 0, List.of(), Map.of(), Domain.EMPTY, Domain.EMPTY, box.minX(), box.minY(), box.minZ(),
							box.maxX(), box.maxY(), box.maxZ()), step);
				}
				case 3 -> map.remove(id);
				case 4 -> map.confirm(x, y, z, 4, map.at(x, y, z, 4, step, 1_000_000).regions(), 0, true, step);
				case 5 -> map.confirm(x, y, z, 4, List.of(), 0, false, step);
				case 6 -> map.forget(x, y, z, 4);
				default -> map.confirm(x, y, z, 4, List.of(id), 0, false, step);
			}

			for (int i = 0; i < cubes.length; i++) {
				RightsGrid after = new RightsGrid(map, ME, Right.BUILD, 4, cubes[i][0], cubes[i][1], cubes[i][2]);
				boolean reported = map.changedSince(version, cubes[i][0] - 1, cubes[i][1] - 1, cubes[i][2] - 1, 18);
				if (!reported) quiet++;
				assertTrue(reported || after.sameAs(before[i]), "step " + step);
			}
		}
		assertTrue(quiet > 500, "most places did not change: " + quiet);
	}

	@Test
	void parentsAndTheGlobalRegionCountEverywhere() {
		RegionMap map = new RegionMap();
		map.put(region("child", 500, 0, 500, 5, 5, 5, "parent"), 0);
		int version = map.areaVersion();
		map.put(region("other", 0, 0, 0, 5, 5, 5), 0);
		assertFalse(map.changedSince(version, 500, 0, 500, 18));
		map.put(region("parent", 0, 0, 0, 5, 5, 5), 0);
		assertTrue(map.changedSince(version, 500, 0, 500, 18));

		version = map.areaVersion();
		assertFalse(map.changedSince(version, 500, 0, 500, 18));
		map.put(global(), 0);
		assertTrue(map.changedSince(version, 9_000, 0, 9_000, 18));
	}
}
