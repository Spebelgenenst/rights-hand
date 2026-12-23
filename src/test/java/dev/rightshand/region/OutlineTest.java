package dev.rightshand.region;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OutlineTest {
	private static Region region(Region.Type type, int minX, int minZ, int maxX, int maxZ) {
		return new Region("r", type, 0, List.of(), Map.of(), Domain.EMPTY, Domain.EMPTY, minX, 0, minZ, maxX, 10, maxZ);
	}

	/** Every column inside has exactly one floor, and every side between inside and outside is close to a wall. */
	private static void check(Region region, PolygonShape shape) {
		Outline outline = Outline.of(region, shape);
		Set<String> floors = new HashSet<>();
		for (Outline.Floor floor : outline.floors()) {
			for (int x = floor.minX(); x < floor.maxX(); x++) {
				for (int z = floor.minZ(); z < floor.maxZ(); z++) assertTrue(floors.add(x + " " + z), floor::toString);
			}
		}
		int columns = 0;
		for (int x = region.minX() - 1; x <= region.maxX() + 1; x++) {
			for (int z = region.minZ() - 1; z <= region.maxZ() + 1; z++) {
				boolean here = inside(region, shape, x, z);
				if (here) {
					columns++;
					assertTrue(floors.contains(x + " " + z));
				}
				if (here != inside(region, shape, x, z - 1)) checkSide(outline, x + 0.5, z);
				if (here != inside(region, shape, x - 1, z)) checkSide(outline, x, z + 0.5);
			}
		}
		assertEquals(columns, floors.size());
		// Everything the walls surround, holes count negative
		long area = 0;
		for (Outline.Wall wall : outline.walls()) area += (long) wall.fromX() * wall.toZ() - (long) wall.toX() * wall.fromZ();
		assertEquals(columns, area / 2.0, columns * 0.1 + 1e-6);
	}

	private static void checkSide(Outline outline, double x, double z) {
		double best = Double.MAX_VALUE;
		for (Outline.Wall wall : outline.walls()) {
			double alongX = wall.toX() - wall.fromX();
			double alongZ = wall.toZ() - wall.fromZ();
			double part = Math.clamp(((x - wall.fromX()) * alongX + (z - wall.fromZ()) * alongZ) / (alongX * alongX + alongZ * alongZ), 0, 1);
			best = Math.min(best, Math.hypot(wall.fromX() + part * alongX - x, wall.fromZ() + part * alongZ - z));
		}
		assertTrue(best <= 1.43, x + " " + z + " is " + best + " away");
	}

	private static boolean inside(Region region, PolygonShape shape, int x, int z) {
		return region.boundsContain(x, 5, z) && (shape == null || shape.contains(x, z));
	}

	@Test
	void box() {
		Region region = region(Region.Type.CUBOID, -5, 3, 20, 9);
		check(region, null);
		assertEquals(4, Outline.of(region, null).walls().size());
		// Between two blocks and in the middle of one
		assertArrayEquals(new int[] {16, 13}, Outline.of(region, null).center());
	}

	@Test
	void randomPolygons() {
		Random random = new Random(3);
		for (int round = 0; round < 200; round++) {
			int[] corners = new int[(3 + random.nextInt(6)) * 2];
			int[] bounds = {99, 99, -99, -99};
			for (int i = 0; i < corners.length; i++) {
				corners[i] = random.nextInt(60) - 30;
				bounds[i % 2] = Math.min(bounds[i % 2], corners[i]);
				bounds[2 + i % 2] = Math.max(bounds[2 + i % 2], corners[i]);
			}
			check(region(Region.Type.POLYGON, bounds[0], bounds[1], bounds[2], bounds[3]), PolygonShape.exact(corners));

			PolygonShape guessed = new PolygonShape();
			for (int i = 0; i < 10; i++) guessed.learn(random.nextInt(40), random.nextInt(40), random.nextBoolean());
			check(region(Region.Type.POLYGON, 0, 0, 39, 39), guessed);
		}
	}

	/** The name of an L or a ring must not be somewhere outside of it. */
	@Test
	void centerIsInside() {
		PolygonShape corner = PolygonShape.exact(new int[] {0, 0, 40, 0, 40, 5, 5, 5, 5, 40, 0, 40});
		Outline outline = Outline.of(region(Region.Type.POLYGON, 0, 0, 40, 40), corner);
		int[] center = outline.center();
		assertTrue(corner.contains(center[0] >> 1, center[1] >> 1), center[0] / 2.0 + " " + center[1] / 2.0);
	}

	@Test
	void slantedSidesAreStraight() {
		for (int width = 20; width <= 80; width += 3) {
			for (int length = 20; length <= 80; length += 7) {
				PolygonShape triangle = PolygonShape.exact(new int[] {0, 0, width, 0, width, length});
				Outline outline = Outline.of(region(Region.Type.POLYGON, 0, 0, width, length), triangle);
				// Two more where the tips are cut off
				assertTrue(outline.walls().size() <= 5, width + " " + length + ": " + outline.walls());
			}
		}
		// But a narrow region is not a line
		PolygonShape narrow = PolygonShape.exact(new int[] {0, 0, 30, 0, 30, 0, 0, 0});
		check(region(Region.Type.POLYGON, 0, 0, 30, 0), narrow);
		assertEquals(4, Outline.of(region(Region.Type.POLYGON, 0, 0, 30, 0), narrow).walls().size());
	}
}
