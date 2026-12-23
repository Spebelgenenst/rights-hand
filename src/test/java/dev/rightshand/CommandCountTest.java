package dev.rightshand;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rightshand.region.RegionMap;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.RegionTracker.Mode;
import dev.rightshand.region.RegionTracker.Settings;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Plays for two hours like a normal player and counts what the server gets. */
class CommandCountTest {
	private final FakeWorldGuard server = new FakeWorldGuard();
	private final Deque<String> chat = new ArrayDeque<>();
	private final Map<String, RegionMap> worlds = new HashMap<>();
	private final RegionTracker tracker = new RegionTracker(command -> this.chat.addAll(this.server.run(command)),
			name -> this.worlds.computeIfAbsent(name, key -> new RegionMap()));
	private final StringBuilder report = new StringBuilder();
	private Settings settings;
	private long now = 1_000_000;
	private double x;
	private double z;
	private int counted;

	private void tick() {
		this.now += 50;
		this.server.position = new int[] {(int) Math.floor(this.x), 64, (int) Math.floor(this.z)};
		this.tracker.tick(this.server.position[0], 64, this.server.position[2], this.now, this.settings);
		while (!this.chat.isEmpty()) this.tracker.message(this.chat.poll().lines().toList(), "world", this.now, this.settings);
	}

	private void walk(double toX, double toZ, double speed) {
		double distance = Math.hypot(toX - this.x, toZ - this.z);
		int ticks = (int) Math.ceil(distance / speed * 20);
		double stepX = (toX - this.x) / ticks;
		double stepZ = (toZ - this.z) / ticks;
		for (int i = 0; i < ticks; i++) {
			this.x += stepX;
			this.z += stepZ;
			this.tick();
		}
	}

	private void count(String what) {
		this.report.append(what).append(' ').append(this.server.commands.size() - this.counted).append(", ");
		this.counted = this.server.commands.size();
	}

	private int play(Settings settings) {
		this.settings = settings;
		// A city with plots
		this.server.cuboid("city", 0, "(none)", "Bob", "(none)", -200, 0, -200, 200, 255, 200);
		for (int i = 0; i < 100; i++) {
			int plotX = -190 + i % 10 * 38;
			int plotZ = -190 + i / 10 * 38;
			this.server.cuboid("plot" + i, 5, "(none)", i == 55 ? "Tester" : "Alice", "(none)", plotX, 0, plotZ, plotX + 29, 255, plotZ + 29);
		}
		Random random = new Random(7);
		for (int i = 0; i < 20; i++) this.walk(random.nextInt(360) - 180, random.nextInt(360) - 180, 5.6);
		this.count("walking through the city");
		for (int i = 0; i < 20 * 60 * 30; i++) this.tick();
		this.count("30 minutes away");
		for (int i = 0; i < 500; i++) this.walk(10 + random.nextInt(12), 10 + random.nextInt(12), 2);
		this.count("building on the own plot");
		this.walk(5000, 300, 30);
		this.walk(-20, -20, 30);
		this.count("flying");
		this.rejoin();
		for (int i = 0; i < 20; i++) this.walk(random.nextInt(360) - 180, random.nextInt(360) - 180, 5.6);
		this.count("city after joining again");
		System.out.println("COMMANDS " + settings.step() + " blocks, " + settings.interval() / 1000 + " s: " + this.report + "together " + this.counted
				+ " in " + (this.now - 1_000_000) / 60_000 + " minutes");
		return this.counted;
	}

	private void rejoin() {
		RegionMap old = this.worlds.get("world");
		RegionMap loaded = new RegionMap();
		loaded.restore(old.store());
		loaded.restoreAnswers(old.answers(this.now, 0), this.now, 0);
		this.worlds.put("world", loaded);
		this.tracker.changeServer(loaded);
	}

	@Test
	void defaultSettings() {
		int sent = this.play(new Settings(Mode.COMBINED, 32, 30_000, 600_000, 30_000));
		assertTrue(sent <= 110, "sent " + sent);
	}

	@Test
	void formerSettings() {
		int sent = this.play(new Settings(Mode.COMBINED, 4, 2_000, 600_000, 30_000));
		assertTrue(sent <= 1500, "sent " + sent);
	}
}
