package dev.rightshand;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rightshand.region.Domain;
import dev.rightshand.region.PlayerIdentity;
import dev.rightshand.region.Region;
import dev.rightshand.region.RegionMap;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.RegionTracker.Mode;
import dev.rightshand.region.RegionTracker.Settings;
import dev.rightshand.region.Right;
import dev.rightshand.region.Rights;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RegionTrackerTest {
	private static final PlayerIdentity ME = PlayerIdentity.of("Tester", "uuid", List.of());

	private final FakeWorldGuard server = new FakeWorldGuard();
	private final Deque<String> chat = new ArrayDeque<>();
	private final Map<String, RegionMap> worlds = new HashMap<>();
	private final RegionTracker tracker = new RegionTracker(command -> this.chat.addAll(this.server.run(command)),
			name -> this.worlds.computeIfAbsent(name, key -> new RegionMap()));
	private Settings settings = new Settings(Mode.COMBINED, 4, 1500, 600_000, 30_000);
	private long now = 1_000_000;
	private int shown;

	/** One client tick; replies arrive before the next one. */
	private void tick(int x) {
		this.now += 50;
		this.server.position = new int[] {x, 64, 0};
		this.tracker.tick(x, 64, 0, this.now, this.settings);
		while (!this.chat.isEmpty()) {
			if (!this.tracker.message(this.chat.poll().lines().toList(), "world", this.now, this.settings)) this.shown++;
		}
	}

	private void stay(int x, int seconds) {
		for (int i = 0; i < seconds * 20; i++) this.tick(x);
	}

	private Rights rights(int x) {
		return this.tracker.rights(x, 64, 0, this.now, ME, Right.BUILD, this.settings);
	}

	@Test
	void standingStillAsksOnce() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 60);
		assertEquals(List.of("rg i", "rg i __global__"), this.server.commands);
		assertEquals(Rights.DENIED, this.rights(0));
		assertEquals(0, this.shown, "replies to the mod's own questions stay hidden");
	}

	@Test
	void answersOvertakenByATeleportAreIgnored() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		this.stay(16, 10);
		assertEquals(Rights.DENIED, this.rights(16));

		// Asked inside, but the server has already moved us out
		this.tracker.recheck(16, 64, 0, this.settings);
		this.now += 50;
		this.server.position = new int[] {-100, 64, 0};
		this.tracker.tick(16, 64, 0, this.now, this.settings);
		this.tracker.teleported();
		this.stay(-100, 5);
		assertEquals(Rights.ALLOWED, this.rights(-100));
		assertEquals(Rights.DENIED, this.rights(16));
		assertEquals(0, this.shown);
	}

	/** Ticks without any answer, and expects the rights to stay the same all the time. */
	private void waitInVain(int x, Rights expected) {
		for (int i = 0; i < 100; i++) {
			this.now += 50;
			this.server.position = new int[] {x, 64, 0};
			this.tracker.tick(x, 64, 0, this.now, this.settings);
			assertEquals(expected, this.rights(x), "x=" + x);
		}
	}

	@Test
	void oldAnswerCountsDuringARecheck() {
		this.server.cuboid("city", 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		this.server.cuboid("plot", 5, "(none)", "Tester", "(none)", 8, 0, -8, 15, 255, 7);
		for (int x : new int[] {2, 10}) {
			Rights expected = x == 2 ? Rights.DENIED : Rights.ALLOWED;
			this.stay(x, 10);
			this.tracker.recheck(x, 64, 0, this.settings);
			this.waitInVain(x, expected);
			this.stay(x, 10);
			// The same when it is just outdated
			this.now += this.settings.maxAge() + 1;
			this.waitInVain(x, expected);
			this.stay(x, 10);
		}
	}

	@Test
	void recheckFindsChangesInOverlappingRegions() {
		this.server.cuboid("city", 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		this.server.cuboid("plot", 5, "(none)", "Tester", "(none)", 8, 0, -8, 15, 255, 7);
		this.stay(10, 10);
		assertEquals(Rights.ALLOWED, this.rights(10));
		this.server.cuboid("plot", 5, "(none)", "Bob", "(none)", 8, 0, -8, 15, 255, 7);
		this.tracker.recheck(10, 64, 0, this.settings);
		this.stay(10, 10);
		assertEquals(Rights.DENIED, this.rights(10));
	}

	@Test
	void knownRegionCountsWhileANewOneIsLookedUp() {
		this.server.cuboid("city", 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		this.stay(10, 10);
		this.server.cuboid("shop", 5, "(none)", "Bob", "(none)", 8, 0, -8, 15, 255, 7);
		this.tracker.recheck(10, 64, 0, this.settings);
		for (int i = 0; i < 200; i++) {
			this.tick(10);
			assertEquals(Rights.DENIED, this.rights(10));
		}
	}

	@Test
	void guessedWorldCountsWhileNoAnswerNamesTheWorld() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		this.stay(16, 10);
		this.tracker.changeServer(this.worlds.get("world"));
		// The wilderness: "no regions" and the global region, without the name of the world
		this.server.position = new int[] {-100, 64, 0};
		for (int i = 0; i < 100; i++) {
			this.now += 50;
			this.tracker.tick(-100, 64, 0, this.now, this.settings);
			while (!this.chat.isEmpty()) this.tracker.message(this.chat.poll().lines().toList(), null, this.now, this.settings);
		}
		assertEquals(Rights.ALLOWED, this.rights(-100));
		assertEquals(Rights.DENIED, this.rights(16));
	}

	@Test
	void guessedWorldCountsUntilTheFirstAnswer() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		this.stay(16, 10);
		this.stay(-10, 10);
		this.tracker.changeServer(this.worlds.get("world"));
		this.waitInVain(16, Rights.DENIED);
		this.tracker.changeServer(this.worlds.get("world"));
		this.waitInVain(-10, Rights.ALLOWED);
		this.tracker.changeServer(null);
		this.waitInVain(16, Rights.UNKNOWN);
	}

	@Test
	void knownBordersNeedNoQuestions() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		for (int x = -16; x < 48; x++) this.stay(x, 2);
		int asked = this.server.commands.size();
		for (int round = 0; round < 5; round++) {
			for (int x = -16; x < 48; x++) {
				this.tick(x);
				assertEquals(x >= 0 && x <= 31 ? Rights.DENIED : Rights.ALLOWED, this.rights(x), "x=" + x);
			}
		}
		assertEquals(asked, this.server.commands.size());
		assertTrue(asked <= 20, "one question per cell, but asked " + asked);
	}

	@Test
	void onAverageNotFasterThanTheInterval() {
		for (int x = 0; x < 2000; x += 2) this.tick(x);
		assertTrue(this.server.commands.size() <= 1000 * 50 / 1500 + 5, "sent " + this.server.commands.size());
	}

	@Test
	void overlappingRegionsAreLookedUpFastAndAlsoAfterWalkingOn() {
		for (String id : List.of("a", "b", "c", "d")) this.server.cuboid(id, 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		this.tick(16);
		this.stay(-100, 3);
		for (String id : List.of("a", "b", "c", "d")) assertTrue(this.tracker.map().knows(List.of(id)), id);
	}

	@Test
	void ownRegionCommandsAreNoticed() {
		this.server.cuboid("mine", 0, "(none)", "Tester", "(none)", 0, 0, -8, 31, 255, 7);
		this.stay(16, 10);
		assertEquals(Rights.ALLOWED, this.rights(16));
		this.server.cuboid("new", 0, "(none)", "Bob", "(none)", 8, 0, -8, 23, 255, 7);
		this.stay(16, 10);
		assertEquals(Rights.ALLOWED, this.rights(16), "nobody told us");

		int asked = this.server.commands.size();
		for (String harmless : List.of("rg i mine", "rg info", "region list", "rg select mine", "spawn", "rg")) {
			this.tracker.playerCommand(harmless, 16, 64, 0, this.now);
		}
		this.stay(16, 10);
		assertTrue(this.server.commands.size() <= asked + 1);

		this.tracker.playerCommand("rg define new Bob", 16, 64, 0, this.now);
		this.stay(16, 4);
		assertEquals(Rights.DENIED, this.rights(16));
	}

	@Test
	void overlappingRegionsAreLookedUpByName() {
		this.server.cuboid("city", 0, "(none)", "Bob", "(none)", -50, 0, -50, 50, 255, 50);
		this.server.cuboid("plot", 1, "(none)", "Tester", "(none)", 0, 0, -8, 7, 255, 7);
		this.stay(1, 10);
		assertEquals(Rights.ALLOWED, this.rights(1));
		this.stay(-1, 5);
		assertEquals(Rights.DENIED, this.rights(-1));
		assertEquals(Rights.ALLOWED, this.rights(2));
	}

	@Test
	void deletedRegionsDisappear() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 5);
		this.server.regions.remove("bobs");
		this.now += 700_000;
		this.stay(0, 5);
		assertEquals(Rights.ALLOWED, this.rights(0));
	}

	@Test
	void newMembershipIsNoticed() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 5);
		assertEquals(Rights.DENIED, this.rights(0));
		this.server.cuboid("bobs", 0, "(none)", "Bob", "Tester", -8, 0, -8, 7, 255, 7);
		this.tracker.recheck(0, 64, 0, this.settings);
		this.stay(0, 5);
		assertEquals(Rights.ALLOWED, this.rights(0));
	}

	@Test
	void storedBordersWorkImmediatelyAndAreVerified() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 5);
		RegionMap loaded = new RegionMap();
		loaded.restore(this.worlds.get("world").store());
		this.worlds.put("world", loaded);
		this.server.commands.clear();
		this.tracker.changeServer(null);
		this.tick(20);
		assertEquals(Rights.DENIED, this.rights(3), "border from disk");
		this.stay(3, 5);
		assertTrue(this.server.commands.size() <= 3, "asked " + this.server.commands);
	}

	@Test
	void resizedRegionsAreNoticedWhereOthersOverlap() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		this.server.cuboid("mine", 5, "(none)", "Tester", "(none)", 0, 0, -8, 15, 255, 7);
		this.stay(8, 8);
		this.stay(24, 8);
		assertEquals(Rights.ALLOWED, this.rights(8));
		assertEquals(Rights.DENIED, this.rights(24));

		// Larger
		this.server.cuboid("mine", 5, "(none)", "Tester", "(none)", 0, 0, -8, 27, 255, 7);
		this.tracker.recheck(24, 64, 0, this.settings);
		this.stay(24, 8);
		assertEquals(Rights.ALLOWED, this.rights(24));
		assertEquals(Rights.ALLOWED, this.rights(27));
		assertEquals(Rights.DENIED, this.rights(28));

		// Smaller
		this.server.cuboid("mine", 5, "(none)", "Tester", "(none)", 0, 0, -8, 19, 255, 7);
		this.tracker.recheck(24, 64, 0, this.settings);
		this.stay(24, 8);
		assertEquals(Rights.DENIED, this.rights(24));
		assertEquals(Rights.DENIED, this.rights(20));
		assertEquals(Rights.ALLOWED, this.rights(19));

		this.server.commands.clear();
		this.stay(24, 30);
		assertEquals(List.of(), this.server.commands, "nothing left to ask");
	}

	@Test
	void repliesWithAPrefixAreUnderstood() {
		for (String prefix : List.of("[WorldEdit]: ", "(FAWE) ", "\u00a78(\u00a74\u00a7lFAWE\u00a78)\u00a77 ", "WorldEdit \u00bb ", "[Server] [WE] ")) {
			RegionTrackerTest test = new RegionTrackerTest();
			test.server.prefix = prefix;
			test.server.cuboid("shop-steve-city", 5, "(none)", "Tester", "(none)", 0, 0, -8, 15, 255, 7);
			test.server.cuboid("city", 0, "(none)", "Bob", "(none)", -50, 0, -50, 50, 255, 50);
			test.stay(-20, 8);
			test.stay(8, 8);
			assertEquals(Rights.DENIED, test.rights(-1), prefix);
			assertEquals(Rights.ALLOWED, test.rights(8), prefix);
			assertEquals(0, test.shown, "nothing in the chat with " + prefix);
			test.server.commands.clear();
			test.stay(8, 30);
			assertEquals(List.of(), test.server.commands, "nothing left to ask with " + prefix);
		}
	}

	@Test
	void outlinesOfPolygonsAreStored() {
		RegionMap map = new RegionMap();
		Region polygon = new Region("poly", Region.Type.POLYGON, 0, List.of(), Map.of(), Domain.parse("Bob"), Domain.EMPTY, 0, 0, 0, 15, 255, 15);
		map.put(polygon, 0);
		map.confirm(2, 64, 4, 4, List.of("poly"), 0, false, 0);
		map.confirm(12, 64, 4, 4, List.of(), 0, false, 0);
		RegionMap loaded = new RegionMap();
		loaded.restore(map.store());
		assertEquals(java.util.Set.of("poly"), loaded.at(4, 64, 4, 4, 0, 1).regions());
		assertEquals(java.util.Set.of(), loaded.at(10, 64, 4, 4, 0, 1).regions());
	}

	@Test
	void denyMessagesOnly() {
		this.settings = new Settings(Mode.DENY_MESSAGES, 4, 1500, 600_000, 30_000);
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 5);
		assertEquals(List.of(), this.server.commands);
		assertEquals(Rights.UNKNOWN, this.rights(0));
		this.tracker.denied(0, 64, 0, this.now, this.settings);
		assertEquals(Rights.DENIED, this.rights(3));
		assertEquals(Rights.UNKNOWN, this.rights(20));
		this.now += 31_000;
		assertEquals(Rights.UNKNOWN, this.rights(0));
	}

	@Test
	void manualCommandTeachesAndStaysVisible() {
		this.settings = new Settings(Mode.DENY_MESSAGES, 4, 1500, 600_000, 30_000);
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.tracker.playerCommand("rg i", 0, 64, 0, this.now);
		this.chat.addAll(this.server.run("rg i"));
		this.tick(0);
		assertEquals(1, this.shown);
		assertEquals(Rights.DENIED, this.rights(5));
	}

	@Test
	void unknownCommandStopsAsking() {
		RegionTracker plain = new RegionTracker(command -> {
			this.server.commands.add(command);
			this.chat.add("Unknown command. Type \"/help\" for help.");
		}, name -> new RegionMap());
		for (int i = 0; i < 2000; i++) {
			this.now += 50;
			plain.tick(i, 64, 0, this.now, this.settings);
			while (!this.chat.isEmpty()) assertTrue(plain.message(List.of(this.chat.poll()), null, this.now, this.settings));
		}
		assertEquals(1, this.server.commands.size());
	}

	@Test
	void silenceBacksOff() {
		RegionTracker mute = new RegionTracker(this.server.commands::add, name -> new RegionMap());
		for (int i = 0; i < 20 * 600; i++) {
			this.now += 50;
			mute.tick(0, 64, 0, this.now, this.settings);
		}
		assertTrue(this.server.commands.size() < 12, "sent " + this.server.commands.size());
	}

	@Test
	void refusedLookups() {
		RegionTracker refused = new RegionTracker(command -> this.chat.add("You don't have permission to do that."), name -> new RegionMap());
		refused.tick(0, 64, 0, this.now, this.settings);
		assertTrue(refused.message(List.of(this.chat.poll()), null, this.now, this.settings));
		assertEquals(Rights.DENIED, refused.rights(0, 64, 0, this.now, ME, Right.BUILD, this.settings));
		assertFalse(refused.message(List.of("You don't have permission to do that."), null, this.now, this.settings),
				"messages nobody asked for stay visible");
	}
}
