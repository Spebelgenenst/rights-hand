package dev.rightshand;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rightshand.region.Domain;
import dev.rightshand.region.PlayerIdentity;
import dev.rightshand.region.Region;
import dev.rightshand.region.RegionColor;
import dev.rightshand.region.RegionMap;
import dev.rightshand.region.Right;
import dev.rightshand.region.Rights;
import dev.rightshand.region.RightsGrid;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class RightsGridTest {
	private static final PlayerIdentity ME = PlayerIdentity.of("Tester", "uuid", List.of());
	private static final int STEP = 4;

	private final RegionMap map = new RegionMap();

	private void region(String id, Region.Type type, int priority, String owner, int... bounds) {
		this.map.put(new Region(id, type, priority, List.of(), Map.of(), Domain.parse(owner), Domain.EMPTY,
				bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]), 0);
	}

	private void global() {
		this.region(Region.GLOBAL_ID, Region.Type.GLOBAL, 0, "", 0, 0, 0, 0, 0, 0);
	}

	private RightsGrid grid(int x, int y, int z) {
		return new RightsGrid(this.map, ME, Right.BUILD, STEP, x, y, z);
	}

	/** The overlay must never disagree with the hand. */
	@Test
	void sameAnswerAsTheHandForRandomRegions() {
		Random random = new Random(1);
		for (int round = 0; round < 200; round++) {
			RegionMap map = new RegionMap();
			map.put(new Region(Region.GLOBAL_ID, Region.Type.GLOBAL, 0, List.of(), Map.of(), Domain.EMPTY, Domain.EMPTY, 0, 0, 0, 0, 0, 0), 0);
			for (int i = 0; i < 5; i++) {
				int x = random.nextInt(30) - 10;
				int y = random.nextInt(30) - 10;
				int z = random.nextInt(30) - 10;
				map.put(new Region("r" + i, random.nextInt(5) == 0 ? Region.Type.POLYGON : Region.Type.CUBOID, random.nextInt(3), List.of(), Map.of(),
						Domain.parse(random.nextBoolean() ? "Tester" : "Bob"), Domain.EMPTY,
						x, y, z, x + random.nextInt(12), y + random.nextInt(12), z + random.nextInt(12)), 0);
			}
			List<String> polygons = map.regions().stream().filter(region -> region.type() == Region.Type.POLYGON).map(Region::id).toList();
			for (int i = 0; i < 6; i++) {
				int x = random.nextInt(18) - 1;
				int y = random.nextInt(18) - 1;
				int z = random.nextInt(18) - 1;
				List<String> ids = map.regions().stream().filter(region -> region.boundsContain(x, y, z)).map(Region::id).toList();
				// Polygons do not fill their box
				boolean outside = random.nextBoolean();
				map.confirm(x, y, z, STEP, outside ? ids.stream().filter(id -> !polygons.contains(id)).toList() : ids, 0, random.nextInt(4) == 0, 0);
			}
			RightsGrid grid = new RightsGrid(map, ME, Right.BUILD, STEP, 0, 0, 0);
			boolean any = false;
			for (int x = -1; x <= 16; x++) {
				for (int y = -1; y <= 16; y++) {
					for (int z = -1; z <= 16; z++) {
						RegionMap.Spot spot = map.at(x, y, z, STEP, 0, 1);
						boolean expected = spot.refused() || map.rights(spot.regions(), ME, Right.BUILD) == Rights.DENIED;
						// The ground below an answer counts as well
						if (!spot.confirmed() && map.at(x, y + 1, z, STEP, 0, 1).refused()) continue;
						assertEquals(expected, grid.denied(x, y, z), "round " + round + " at " + x + " " + y + " " + z);
						any |= expected;
					}
				}
			}
			if (any) assertFalse(grid.isEmpty());
		}
	}

	@Test
	void bordersAreExact() {
		this.global();
		this.region("bobs", Region.Type.CUBOID, 0, "Bob", 4, 0, 4, 11, 255, 40);
		RightsGrid grid = this.grid(0, 64, 0);
		assertTrue(grid.border(4, 70, 8, -1, 0, 0));
		assertTrue(grid.border(11, 70, 8, 1, 0, 0));
		assertTrue(grid.border(5, 70, 4, 0, 0, -1));
		assertFalse(grid.border(5, 70, 8, -1, 0, 0));
		assertFalse(grid.border(3, 70, 8, 1, 0, 0), "only seen from the side without rights");
		assertFalse(grid.border(5, 70, 15, 0, 0, 1), "goes on in the next section");
	}

	@Test
	void ownPlotIsAHoleWithBorders() {
		this.global();
		this.region("city", Region.Type.CUBOID, 0, "Bob", -50, 0, -50, 50, 255, 50);
		this.region("plot", Region.Type.CUBOID, 1, "Tester", 5, 0, 5, 9, 255, 9);
		RightsGrid grid = this.grid(0, 64, 0);
		assertTrue(grid.denied(4, 64, 6));
		assertFalse(grid.denied(5, 64, 6));
		assertTrue(grid.border(4, 64, 6, 1, 0, 0));
	}

	@Test
	void polygonsAreGuessedFromTheAnswers() {
		this.global();
		this.region("poly", Region.Type.POLYGON, 0, "Bob", 0, 0, 0, 15, 255, 15);
		assertTrue(this.grid(0, 64, 0).denied(15, 64, 15), "the whole box at first");
		assertTrue(this.grid(0, 64, 0).border(15, 64, 5, 1, 0, 0));

		int version = this.map.areaVersion();
		this.map.confirm(2, 64, 4, STEP, List.of("poly"), 0, false, 0);
		this.map.confirm(12, 64, 4, STEP, List.of(), 0, false, 0);
		assertTrue(this.map.areaVersion() > version);
		RightsGrid grid = this.grid(0, 64, 0);
		assertTrue(grid.denied(6, 64, 4));
		assertFalse(grid.denied(8, 64, 4));
		assertTrue(grid.border(7, 64, 4, 1, 0, 0), "half way between both answers");
		assertFalse(this.grid(0, 128, 0).denied(12, 130, 4), "the same at every height");
	}

	@Test
	void anotherPolygonAnswerAtTheSameSpotStartsOver() {
		this.global();
		this.region("poly", Region.Type.POLYGON, 0, "Bob", 0, 0, 0, 15, 255, 15);
		this.map.confirm(2, 64, 4, STEP, List.of("poly"), 0, false, 0);
		this.map.confirm(12, 64, 4, STEP, List.of(), 0, false, 0);
		assertEquals(null, this.map.nextNamed());
		this.map.confirm(12, 64, 4, STEP, List.of("poly"), 0, false, 0);
		assertEquals(null, this.map.nextNamed(), "once can be a mistake");
		this.map.confirm(12, 64, 4, STEP, List.of("poly"), 0, false, 0);
		assertTrue(this.grid(0, 64, 0).denied(8, 64, 4));
		assertEquals("poly", this.map.nextNamed(), "looked up again");
	}

	@Test
	void ownRegionsAndTheirBorders() {
		this.global();
		this.region("mine", Region.Type.CUBOID, 0, "Tester", 0, 0, 0, 7, 255, 15);
		this.region("next", Region.Type.CUBOID, 0, "Tester", 8, 0, 0, 12, 255, 15);
		this.region("bobs", Region.Type.CUBOID, 5, "Bob", 0, 0, 0, 3, 255, 15);
		RightsGrid grid = this.grid(0, 64, 0);
		assertTrue(grid.own(1, 64, 1) && grid.denied(1, 64, 1), "mine, but Bob's region is on top");
		assertTrue(grid.own(6, 64, 1) && !grid.denied(6, 64, 1));
		assertFalse(grid.own(13, 64, 1));
		assertTrue(grid.ownBorder(7, 64, 1, 1, 0, 0) && grid.ownBorder(8, 64, 1, -1, 0, 0), "each region has its own line");
		assertFalse(grid.ownBorder(3, 64, 1, 1, 0, 0));
		assertFalse(grid.ownBorder(13, 64, 1, -1, 0, 0));
	}

	@Test
	void childrenOfOwnRegionsAreOwn() {
		this.global();
		this.region("city", Region.Type.CUBOID, 0, "Tester", 100, 0, 0, 107, 255, 15);
		this.map.put(new Region("plot", Region.Type.CUBOID, 1, List.of("city"), Map.of(), Domain.EMPTY, Domain.EMPTY, 0, 0, 0, 7, 255, 7), 0);
		assertTrue(this.grid(0, 64, 0).own(1, 64, 1));
	}

	@Test
	void sameGridIsRecognized() {
		this.global();
		this.region("bobs", Region.Type.CUBOID, 0, "Bob", 4, 0, 4, 11, 255, 40);
		RightsGrid before = this.grid(0, 64, 0);
		this.region("far", Region.Type.CUBOID, 0, "Bob", 400, 0, 4, 411, 255, 40);
		assertTrue(before.sameAs(this.grid(0, 64, 0)));
		this.region("bobs", Region.Type.CUBOID, 0, "Bob", 5, 0, 4, 11, 255, 40);
		assertFalse(before.sameAs(this.grid(0, 64, 0)));
	}

	@Test
	void linesOfCuboidsStayBesidePolygons() {
		this.global();
		this.region("poly", Region.Type.POLYGON, 0, "Bob", 0, 0, 0, 15, 255, 15);
		this.region("mine", Region.Type.CUBOID, 1, "Tester", 6, 0, 0, 9, 255, 15);
		this.map.confirm(4, 64, 4, STEP, List.of("poly"), 0, false, 0);
		assertTrue(this.grid(0, 64, 0).border(5, 64, 5, 1, 0, 0));
	}

	@Test
	void nothingToDoWhereNothingIsKnownOrEverythingIsAllowed() {
		assertTrue(this.grid(0, 64, 0).isEmpty());
		this.global();
		assertTrue(this.grid(0, 64, 0).isEmpty());
		int version = this.map.areaVersion();
		this.map.confirm(4, 64, 4, STEP, List.of(), 0, false, 0);
		assertEquals(version, this.map.areaVersion(), "an ordinary answer changes no area");
	}

	/** Compares the colors of regions with looking at every region for every block. */
	@Test
	void ownColorForEachRegion() {
		Random random = new Random(5);
		for (int round = 0; round < 200; round++) {
			RegionMap map = new RegionMap();
			int count = 1 + random.nextInt(6);
			for (int i = 0; i < count; i++) {
				int x = random.nextInt(30) - 10;
				int y = random.nextInt(30) - 10;
				int z = random.nextInt(30) - 10;
				map.put(new Region("r" + i, Region.Type.CUBOID, random.nextInt(2), List.of(), Map.of(), Domain.parse(random.nextBoolean() ? "Tester" : "Bob"),
						Domain.EMPTY, x, y, z, x + random.nextInt(12), y + random.nextInt(12), z + random.nextInt(12)), 0);
			}
			int colored = 1 + random.nextInt(3);
			RightsGrid grid = new RightsGrid(map, ME, Right.BUILD, STEP, colored, true, 0, 0, 0);
			boolean any = false;
			for (int x = -1; x <= 16; x++) {
				for (int y = -1; y <= 16; y++) {
					for (int z = -1; z <= 16; z++) {
						Region best = best(map, colored, x, y, z, null);
						String place = "round " + round + " at " + x + " " + y + " " + z;
						assertEquals(best == null ? 0 : kind(best), grid.kinds(x, y, z), place);
						assertEquals(best == null ? 0 : RegionColor.of(best.id()), grid.color(x, y, z), place);
						any |= best != null;
						if (x == 16) continue;
						Region ending = best(map, colored, x, y, z, new int[] {x + 1, y, z});
						assertEquals(ending == null ? 0 : kind(ending), grid.borders(x, y, z, 1, 0, 0), place);
						assertEquals(ending == null ? 0 : RegionColor.of(ending.id()), grid.borderColor(x, y, z, 1, 0, 0), place);
					}
				}
			}
			assertEquals(!any, grid.isEmpty());
		}
	}

	private static int kind(Region region) {
		return region.owners().contains(ME) ? RightsGrid.OWN : RightsGrid.OTHER;
	}

	/** @param outside a block the region must not reach, or null */
	private static Region best(RegionMap map, int colored, int x, int y, int z, int[] outside) {
		return map.regions().stream()
				.filter(region -> region.boundsContain(x, y, z) && (kind(region) & colored) != 0)
				.filter(region -> outside == null || !region.boundsContain(outside[0], outside[1], outside[2]))
				.min(java.util.Comparator.comparingInt((Region region) -> -region.priority())
						.thenComparingInt(region -> (region.maxX() - region.minX() + 1) * (region.maxY() - region.minY() + 1) * (region.maxZ() - region.minZ() + 1))
						.thenComparing(Region::id)).orElse(null);
	}

	@Test
	void landWithoutARegionCanBeLeftOut() {
		this.map.put(new Region(Region.GLOBAL_ID, Region.Type.GLOBAL, 0, List.of(), Map.of("passthrough", new Region.StateFlag(false, Region.Group.ALL)), Domain.EMPTY, Domain.EMPTY, 0, 0, 0, 0, 0, 0), 0);
		this.region("bobs", Region.Type.CUBOID, 0, "Bob", 4, 0, 4, 7, 255, 15);
		this.region("mine", Region.Type.CUBOID, 0, "Tester", 8, 0, 4, 11, 255, 15);
		RightsGrid with = this.grid(0, 64, 0);
		RightsGrid without = new RightsGrid(this.map, ME, Right.BUILD, STEP, 0, false, 0, 64, 0);
		assertTrue(with.denied(1, 64, 8) && with.denied(5, 64, 8) && !with.denied(9, 64, 8));
		assertFalse(with.border(4, 64, 8, -1, 0, 0), "red on both sides");
		assertFalse(without.denied(1, 64, 8));
		assertTrue(without.denied(5, 64, 8));
		assertTrue(without.border(4, 64, 8, -1, 0, 0), "now this is where red ends");
		assertTrue(without.own(9, 64, 8) && !without.denied(9, 64, 8));
		assertFalse(with.sameAs(without));
		assertTrue(new RightsGrid(this.map, ME, Right.BUILD, STEP, 0, false, 320, 64, 0).isEmpty());
		assertFalse(this.grid(320, 64, 0).isEmpty());
	}
}
