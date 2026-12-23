package dev.rightshand;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.rightshand.region.PlayerIdentity;
import dev.rightshand.region.RegionMap;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.RegionTracker.Mode;
import dev.rightshand.region.RegionTracker.Settings;
import dev.rightshand.region.Right;
import dev.rightshand.region.Rights;
import dev.rightshand.region.RightsGrid;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Walks through regions that overlap in every way and compares hand and overlay with the truth. */
class OverlapTest {
	private static final PlayerIdentity ME = PlayerIdentity.of("Tester", "uuid", List.of());
	private static final Settings SETTINGS = new Settings(Mode.COMBINED, 4, 2000, 600_000, 30_000);
	private static final int Y = 64;

	private final FakeWorldGuard server = new FakeWorldGuard();
	private final Deque<String> chat = new ArrayDeque<>();
	private final Map<String, RegionMap> worlds = new HashMap<>();
	private final RegionTracker tracker = new RegionTracker(command -> this.chat.addAll(this.server.run(command)),
			name -> this.worlds.computeIfAbsent(name, key -> new RegionMap()));
	private long now = 1_000_000;

	private void stay(int x, int z, int ticks) {
		this.server.position = new int[] {x, Y, z};
		for (int i = 0; i < ticks; i++) {
			this.now += 50;
			this.tracker.tick(x, Y, z, this.now, SETTINGS);
			while (!this.chat.isEmpty()) this.tracker.message(this.chat.poll().lines().toList(), "world", this.now, SETTINGS);
		}
	}

	private void add(Random random, int id) {
		int x = random.nextInt(28);
		int z = random.nextInt(28);
		boolean mine = random.nextInt(2) == 0;
		this.server.cuboid("r" + id, random.nextInt(3), "(none)", mine ? "Tester" : "Bob", "(none)",
				x, 0, z, x + 3 + random.nextInt(14), 255, z + 3 + random.nextInt(14));
	}

	/** The highest priority decides, and there I have to be in every region. */
	private Rights truth(int x, int z) {
		int priority = Integer.MIN_VALUE;
		boolean allowed = true;
		for (FakeWorldGuard.Box box : this.server.regions.values()) {
			if (box.id().equals("__global__") || !box.contains(new int[] {x, Y, z})) continue;
			int here = Integer.parseInt(box.head().substring(box.head().lastIndexOf('=') + 1));
			boolean mine = box.owners().equals("Tester");
			if (here > priority) {
				priority = here;
				allowed = mine;
			} else if (here == priority) {
				allowed &= mine;
			}
		}
		return allowed ? Rights.ALLOWED : Rights.DENIED;
	}

	@Test
	void walkingThroughRandomOverlaps() {
		for (int round = 0; round < 40; round++) {
			Random random = new Random(round);
			this.server.regions.keySet().removeIf(id -> !id.equals("__global__"));
			this.worlds.clear();
			this.tracker.changeWorld();
			for (int i = 0; i < 7; i++) this.add(random, i);

			for (int z = 0; z < 48; z += 4) {
				for (int x = 0; x < 48; x++) this.stay(x, z, 10);
			}
			for (int i = 0; i < 40; i++) {
				int x = random.nextInt(48);
				int z = random.nextInt(48);
				this.stay(x, z, 400);
				assertEquals(this.truth(x, z), this.tracker.rights(x, Y, z, this.now, ME, Right.BUILD, SETTINGS), "hand, round " + round + " at " + x + " " + z);
			}
			for (int cubeX = 0; cubeX < 48; cubeX += 16) {
				for (int cubeZ = 0; cubeZ < 48; cubeZ += 16) {
					RightsGrid grid = new RightsGrid(this.tracker.areas(), ME, Right.BUILD, 4, cubeX, Y, cubeZ);
					for (int x = cubeX; x < cubeX + 16; x++) {
						for (int z = cubeZ; z < cubeZ + 16; z++) {
							assertEquals(this.truth(x, z) == Rights.DENIED, grid.denied(x, Y, z), "overlay, round " + round + " at " + x + " " + z);
						}
					}
				}
			}
		}
	}
}
