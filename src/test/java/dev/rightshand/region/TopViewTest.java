package dev.rightshand.region;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class TopViewTest {
	private static final PlayerIdentity ME = PlayerIdentity.of("Tester", "uuid", List.of());

	private final RegionMap map = new RegionMap();

	private void region(String id, Region.Type type, int priority, String owner, List<String> parents, int... bounds) {
		this.map.put(new Region(id, type, priority, parents, Map.of(), Domain.parse(owner), Domain.EMPTY,
				bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]), 0);
	}

	private void cuboid(String id, String owner, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
		this.region(id, Region.Type.CUBOID, 0, owner, List.of(), minX, minY, minZ, maxX, maxY, maxZ);
	}

	private TopView view() {
		return TopView.prepare(this.map, ME, Right.BUILD).get();
	}

	private static int at(TopView view, int x, int z) {
		short[] chunk = view.chunk(x >> 4, z >> 4);
		return chunk == null ? 0 : chunk[(z & 15) << 4 | x & 15];
	}

	@Test
	void colorsAndBorders() {
		this.cuboid("bobs", "Bob", 10, -64, 3, 20, 319, 5);
		TopView view = this.view();
		assertEquals(0, at(view, 9, 4));
		assertEquals(TopView.DENIED | TopView.DENIED_BORDER, at(view, 10, 4));
		assertEquals(TopView.DENIED, at(view, 11, 4));
		assertEquals(TopView.DENIED, at(view, 15, 4));
		assertEquals(TopView.DENIED, at(view, 16, 4));
		assertEquals(TopView.DENIED | TopView.DENIED_BORDER, at(view, 20, 4));
		assertEquals(TopView.DENIED | TopView.DENIED_BORDER, at(view, 16, 5));
		assertEquals(0, at(view, 16, 6));
		assertNull(view.chunk(0, 1));
		assertNull(view.chunk(-1, 0));
	}

	@Test
	void ownPlotInsideOfACityThatIsNotAsTall() {
		this.cuboid("city", "Bob", 0, -64, 0, 40, 319, 40);
		this.region("plot", Region.Type.CUBOID, 1, "Tester", List.of("city"), 10, 50, 10, 20, 90, 20);
		TopView view = this.view();
		assertEquals(TopView.OWN, at(view, 15, 15));
		assertEquals(TopView.OWN | TopView.OWN_BORDER, at(view, 10, 15));
		assertEquals(TopView.DENIED | TopView.DENIED_BORDER, at(view, 9, 15));
		assertEquals(TopView.DENIED, at(view, 5, 15));
		assertEquals(List.of("plot", "city"), view.at(15, 15).stream().map(Region::id).toList());
	}

	/** Several small regions above each other: the one at normal ground counts. */
	@Test
	void theHeightCloseToTheGroundWins() {
		this.cuboid("cave", "Tester", 0, -60, 0, 5, 0, 5);
		this.cuboid("house", "Bob", 0, 60, 0, 5, 70, 5);
		this.cuboid("sky", "Tester", 0, 200, 0, 5, 220, 5);
		assertEquals(TopView.DENIED, at(this.view(), 2, 2) & 3);
		this.map.remove("house");
		assertEquals(TopView.OWN, at(this.view(), 2, 2) & 3);
	}

	@Test
	void lockedWorld() {
		this.map.put(new Region(Region.GLOBAL_ID, Region.Type.GLOBAL, 0, List.of(), Map.of("passthrough", new Region.StateFlag(false, Region.Group.ALL)),
				Domain.EMPTY, Domain.EMPTY, 0, 0, 0, 0, 0, 0), 0);
		TopView view = this.view();
		assertTrue(view.hasAnything(5000, 5000, 512, true));
		assertEquals(TopView.DENIED, at(view, 5000, -5000));

		// Without the land around regions
		assertFalse(view.hasAnything(5000, 5000, 512, false));
		assertNull(view.chunk(300, 300, 0, false));
		this.cuboid("bobs", "Bob", 4, 0, 4, 7, 255, 15);
		short[] chunk = this.view().chunk(0, 0, 0, false);
		assertEquals(0, chunk[8 * 16 + 1]);
		assertEquals(TopView.DENIED | TopView.DENIED_BORDER, chunk[8 * 16 + 4]);
		assertEquals(TopView.DENIED, chunk[8 * 16 + 5]);
	}

	/** The map must never disagree with the hand where all heights are the same. */
	@Test
	void sameAnswerAsTheHandForRandomRegions() {
		Random random = new Random(3);
		int denied = 0;
		for (int round = 0; round < 300; round++) {
			List<RegionMap.ExactRegion> regions = new ArrayList<>();
			regions.add(new RegionMap.ExactRegion(new Region(Region.GLOBAL_ID, Region.Type.GLOBAL, 0, List.of(), Map.of(), Domain.EMPTY, Domain.EMPTY, 0, 0, 0, 0, 0, 0), null));
			for (int i = 0; i < 6; i++) {
				int x = random.nextInt(30) - 20;
				int z = random.nextInt(30) - 20;
				int maxX = x + random.nextInt(20);
				int maxZ = z + random.nextInt(20);
				int[] corners = random.nextInt(3) == 0 ? new int[] {x, z, maxX, z, x, maxZ} : null;
				List<String> parents = i > 0 && random.nextInt(3) == 0 ? List.of("r0") : List.of();
				regions.add(new RegionMap.ExactRegion(new Region("r" + i, corners == null ? Region.Type.CUBOID : Region.Type.POLYGON, random.nextInt(3), parents, Map.of(),
						Domain.parse(random.nextBoolean() ? "Tester" : "Bob"), Domain.EMPTY, x, -64, z, maxX, 319, maxZ), corners));
			}
			RegionMap map = new RegionMap();
			map.update(regions, List.of(), false);
			TopView view = TopView.of(regions, false, ME, Right.BUILD);
			for (int x = -32; x < 32; x++) {
				for (int z = -32; z < 32; z++) {
					boolean expected = map.rights(map.known(x, 70, z), ME, Right.BUILD) == Rights.DENIED;
					assertEquals(expected, (at(view, x, z) & TopView.DENIED) != 0, x + " " + z + " in round " + round);
					if (expected) denied++;
				}
			}
		}
		assertTrue(denied > 10_000);
	}

	@Test
	void lookOnlyChangesWhereSomethingChanges() {
		this.cuboid("a", "Bob", 0, 0, 0, 10, 100, 10);
		this.cuboid("b", "Bob", 1000, 0, 0, 1010, 100, 10);
		TopView before = this.view();
		this.cuboid("b", "Bob", 1000, 0, 0, 1011, 100, 10);
		TopView after = this.view();
		assertEquals(before.look(0, 0, 512), after.look(0, 0, 512));
		assertNotEquals(before.look(512, 0, 512), after.look(512, 0, 512));
		// The border is drawn next to it as well
		this.cuboid("c", "Bob", 512, 0, 0, 520, 100, 10);
		assertNotEquals(after.look(0, 0, 512), this.view().look(0, 0, 512));
	}

	@Test
	void doesNotNoticeLaterChanges() {
		this.region("poly", Region.Type.POLYGON, 0, "Bob", List.of(), 0, 0, 0, 10, 100, 10);
		TopView view = this.view();
		short[] before = view.chunk(0, 0);
		this.map.confirm(5, 50, 5, 4, List.of(), 0, false, 0);
		this.map.remove("poly");
		assertArrayEquals(before, view.chunk(0, 0));
		assertNull(this.view().chunk(0, 0));
	}

	/** Prints how long the maps need on a server with many regions. */
	@Test
	void manyRegions() {
		Random random = new Random(5);
		List<RegionMap.ExactRegion> regions = new ArrayList<>();
		for (int i = 0; i < 20_000; i++) {
			int x = random.nextInt(8000);
			int z = random.nextInt(8000);
			regions.add(new RegionMap.ExactRegion(new Region("r" + i, Region.Type.CUBOID, 0, List.of(), Map.of(), Domain.parse("Bob"), Domain.EMPTY,
					x, -64, z, x + 30, 319, z + 30), null));
		}
		RegionMap map = new RegionMap();
		map.update(regions, List.of(), false);
		for (int round = 0; round < 5; round++) {
			long start = System.nanoTime();
			Supplier<TopView> prepared = TopView.prepare(map, ME, Right.BUILD);
			long onGameThread = System.nanoTime();
			TopView view = prepared.get();
			long copied = System.nanoTime();
			long look = 0;
			for (int i = 0; i < 64; i++) look += view.look((i & 7) * 512, (i >> 3) * 512, 512);
			long looked = System.nanoTime();
			for (int i = 0; i < 1024; i++) view.chunk(i & 31, i >> 5);
			long drawn = System.nanoTime();
			System.out.printf("SPEED on the game thread %.1f ms, copy %.1f ms, 64 squares %.1f ms, 1024 chunks %.1f ms (%d)%n", (onGameThread - start) / 1e6, (copied - onGameThread) / 1e6, (looked - copied) / 1e6, (drawn - looked) / 1e6, look & 1);
		}
	}

	@Test
	void ownColorForEachRegion() {
		this.cuboid("city", "Bob", 0, -64, 0, 40, 319, 40);
		this.cuboid("plot", "Tester", 10, -64, 10, 20, 319, 20);
		TopView view = this.view();
		int city = RegionColor.of("city") << TopView.COLOR_SHIFT;
		int plot = RegionColor.of("plot") << TopView.COLOR_SHIFT;
		assertEquals(TopView.DENIED | TopView.DENIED_BORDER | city, at(view, 0, 5, 3));
		assertEquals(TopView.DENIED | city, at(view, 5, 5, 3));
		// The city goes on below the plot, only the plot ends here
		assertEquals(TopView.DENIED | city, at(view, 9, 15, 3));
		assertEquals(TopView.OWN | TopView.OWN_BORDER | plot, at(view, 10, 15, 3));
		assertEquals(TopView.OWN | plot, at(view, 15, 15, 3));
		// Without own regions the city shows through
		assertEquals(TopView.DENIED | city, at(view, 15, 15, TopView.DENIED));
		assertEquals(TopView.OWN | plot, at(view, 15, 15, TopView.OWN));
		assertEquals(0, at(view, 5, 5, TopView.OWN));
	}

	private static int at(TopView view, int x, int z, int colored) {
		short[] chunk = view.chunk(x >> 4, z >> 4, colored, true);
		return chunk == null ? 0 : chunk[(z & 15) << 4 | x & 15];
	}
}
