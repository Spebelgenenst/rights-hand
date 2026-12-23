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
import java.util.ArrayList;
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

	private boolean denies(String name, int x) {
		return this.tracker.denies(x, 64, 0, this.now, PlayerIdentity.of(name, "other", List.of()), Right.BUILD, this.settings);
	}

	@Test
	void otherPlayersNeverCauseCommands() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "Alex*", -8, 0, -8, 7, 255, 7);
		this.server.cuboid("club", 0, "(none)", "Bob", "g:vip", 40, 0, -8, 47, 255, 7);
		assertFalse(this.denies("Stranger", 0), "nothing is known yet");
		this.stay(0, 30);
		int commands = this.server.commands.size();
		assertTrue(this.denies("Stranger", 0));
		assertFalse(this.denies("Bob", 0) || this.denies("alex", 0));
		// The own rights do not matter
		assertTrue(this.denies("Tester", 0));
		assertFalse(this.denies("Stranger", 12), "outside");
		assertFalse(this.denies("Stranger", 44), "nobody was there yet");
		assertEquals(commands, this.server.commands.size());

		this.stay(44, 30);
		assertEquals(Rights.DENIED, this.rights(44));
		assertFalse(this.denies("Stranger", 44), "could be in the group");
		assertTrue(this.denies("Stranger", 0));
		assertEquals(0, this.shown);
	}

	@Test
	void unknownMembersCouldBeAnybody() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "2 unknown uuids", -8, 0, -8, 7, 255, 7);
		this.stay(0, 30);
		assertEquals(Rights.DENIED, this.rights(0));
		assertFalse(this.denies("Stranger", 0));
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
		for (int x = 0; x < 2000; x++) for (int i = 0; i < 2; i++) this.tick(x);
		assertTrue(this.server.commands.size() <= 4000 * 50 / 1500 + 5, "sent " + this.server.commands.size());
	}

	@Test
	void overlappingRegionsAreLookedUpFastAndAlsoAfterWalkingOn() {
		for (String id : List.of("a", "b", "c", "d")) this.server.cuboid(id, 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		this.tick(16);
		this.stay(-100, 3);
		for (String id : List.of("a", "b", "c", "d")) assertTrue(this.tracker.map().knows(List.of(id)), id);
	}

	@Test
	void nothingIsAskedWhileAway() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 5);
		this.server.commands.clear();
		this.stay(0, 3 * 3600);
		assertEquals(List.of(), this.server.commands);
		this.tick(1);
		assertEquals(List.of("rg i"), this.server.commands, "back again");

		// The key still works while standing still
		this.stay(1, 120);
		this.server.commands.clear();
		this.server.cuboid("bobs", 0, "(none)", "Tester", "(none)", -8, 0, -8, 7, 255, 7);
		this.tracker.recheck(1, 64, 0, this.settings);
		this.stay(1, 10);
		assertEquals(List.of("rg i", "rg i __global__"), this.server.commands);
		assertEquals(Rights.ALLOWED, this.rights(1));
	}

	@Test
	void nothingIsAskedWhilePassingBy() {
		this.stay(0, 5);
		this.server.commands.clear();
		for (int x = 0; x < 3000; x++) this.tick(x);
		// The speed is only known after a second
		assertTrue(this.server.commands.size() <= 4, "asked " + this.server.commands.size());
		this.stay(3000, 3);
		assertEquals(Rights.ALLOWED, this.rights(3000));
		assertTrue(this.tracker.map().at(3000, 64, 0, 4, this.now, 600_000).confirmed());
	}

	@Test
	void rarerRechecksWhileNothingChanges() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 5);
		this.server.commands.clear();
		// Moving within one cell
		for (int i = 0; i < 2 * 5 * 60; i++) this.stay(i % 2, 30);
		assertTrue(this.server.commands.size() >= 5 && this.server.commands.size() <= 7, "asked in five hours: " + this.server.commands);

		// A change makes it careful again
		this.server.cuboid("bobs", 0, "(none)", "Tester", "(none)", -8, 0, -8, 7, 255, 7);
		for (int i = 0; i < 2 * 81; i++) this.stay(i % 2, 30);
		assertEquals(Rights.ALLOWED, this.rights(0));
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		for (int i = 0; i < 2 * 11; i++) this.stay(i % 2, 30);
		assertEquals(Rights.DENIED, this.rights(0));
	}

	@Test
	void expectedRefusalsTeachNothing() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 5);
		this.server.commands.clear();
		for (int i = 0; i < 5; i++) {
			this.tracker.denied(0, 64, 0, this.rights(0) == Rights.DENIED, this.now, this.settings);
			this.stay(0, 70);
		}
		assertEquals(List.of(), this.server.commands);
		this.tracker.denied(0, 64, 0, false, this.now, this.settings);
		this.stay(0, 5);
		assertEquals(List.of("rg i"), this.server.commands);
	}

	/** Leaves and joins again after some time, with everything that was stored. */
	private void joinAgain(long away) {
		long offset = 5_000_000_000L;
		RegionMap old = this.worlds.get("world");
		var gson = new com.google.gson.Gson();
		RegionMap.Answers answers = gson.fromJson(gson.toJson(old.answers(this.now, offset)), RegionMap.Answers.class);
		// The clock of the game starts somewhere else each time
		this.now = 70_000;
		RegionMap loaded = new RegionMap();
		loaded.restore(old.store());
		loaded.restoreAnswers(answers, this.now, offset + 1_000_000 - 70_000 + away + this.elapsed);
		this.worlds.put("world", loaded);
		this.tracker.changeServer(loaded);
		this.server.commands.clear();
	}

	private long elapsed;

	@Test
	void joiningAgainAsksOnlyOnce() {
		this.server.cuboid("city", 0, "(none)", "Bob", "(none)", -50, 0, -50, 50, 255, 50);
		this.server.cuboid("plot", 1, "(none)", "Tester", "(none)", 0, 0, -8, 7, 255, 7);
		for (int x = -20; x < 20; x++) this.stay(x, 3);
		this.elapsed = this.now - 1_000_000;
		this.joinAgain(60_000);
		for (int x = -20; x < 20; x++) this.stay(x, 1);
		assertEquals(List.of("rg i"), this.server.commands, "only to find out which world it is");
		assertEquals(Rights.ALLOWED, this.rights(3));
		assertEquals(Rights.DENIED, this.rights(-3));
	}

	@Test
	void answersFromBeforeAWorldChangeAreOnlyHidden() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", 0, 0, -8, 31, 255, 7);
		this.server.cuboid("more", 0, "(none)", "Bob", "(none)", 0, 0, -8, 9, 255, 7);
		for (int x : new int[] {16, 5, -100}) {
			RegionTrackerTest test = new RegionTrackerTest();
			test.server.regions.putAll(this.server.regions);
			test.server.position = new int[] {x, 64, 0};
			test.now += 50;
			test.tracker.tick(x, 64, 0, test.now, test.settings);
			assertEquals(1, test.server.commands.size());
			test.tracker.changeWorld();
			while (!test.chat.isEmpty()) assertTrue(test.tracker.message(test.chat.poll().lines().toList(), "world", test.now, test.settings));
			assertTrue(test.worlds.isEmpty() && test.tracker.map().regions().isEmpty(), "at " + x);
			test.server.regions.keySet().removeAll(List.of("bobs", "more"));
			test.stay(x, 5);
			assertEquals(Rights.ALLOWED, test.rights(x));
			assertEquals(0, test.shown);
		}
	}

	/** Another server behind the same address with the same world name. */
	@Test
	void aContradictionMakesItAskEverythingAgain() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", 0, 0, -8, 20, 255, 7);
		for (int x = -20; x < 40; x++) this.stay(x, 3);
		this.elapsed = this.now - 1_000_000;
		this.joinAgain(60_000);
		this.server.regions.remove("bobs");
		this.server.cuboid("spawn", 0, "(none)", "Bob", "(none)", -20, 0, -8, -10, 255, 7);
		this.stay(-15, 5);
		assertEquals(Rights.DENIED, this.rights(-15));
		this.stay(10, 5);
		assertEquals(Rights.ALLOWED, this.rights(10));
	}

	@Test
	void oldAnswersAreCheckedAfterJoining() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 5);
		this.elapsed = this.now - 1_000_000;
		this.joinAgain(700_000);
		this.server.cuboid("bobs", 0, "(none)", "Tester", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(1, 10);
		assertEquals(Rights.ALLOWED, this.rights(1));
	}

	private RegionTracker.PullState pull(int x, int seconds) {
		this.tracker.startPull();
		this.server.commands.clear();
		this.stay(x, seconds);
		return this.tracker.pullProgress().state();
	}

	@Test
	void pullsEverything() {
		for (boolean split : new boolean[] {false, true}) {
			RegionTrackerTest test = new RegionTrackerTest();
			test.server.splitLines = split;
			for (int i = 0; i < 20; i++) test.server.cuboid("r-" + i, 0, "(none)", "Bob", "(none)", i * 100, 0, 0, i * 100 + 20, 255, 20);
			test.stay(-50, 5);
			assertEquals(RegionTracker.PullState.DONE, test.pull(-50, 40));
			assertEquals(null, test.tracker.pullProgress(), "only told once");
			// Three pages and the regions, the global one was known already
			assertEquals(23, test.server.commands.size(), test.server.commands.toString());
			assertEquals(21, test.tracker.map().regions().size());
			assertEquals(0, test.shown);
			assertEquals(Rights.DENIED, test.rights(1510));

			// Now there is nothing left to find out by walking around
			test.server.commands.clear();
			for (int x = -50; x < 1000; x += 5) {
				test.stay(x, 1);
				assertEquals(x >= 0 && x % 100 <= 20 ? Rights.DENIED : Rights.ALLOWED, test.rights(x), "x=" + x);
			}
			assertEquals(List.of(), test.server.commands);

			// The key asks again
			test.server.cuboid("new", 0, "(none)", "Bob", "(none)", 950, 0, 0, 999, 255, 20);
			test.tracker.recheck(995, 64, 0, test.settings);
			test.stay(995, 5);
			assertEquals(Rights.DENIED, test.rights(995));
		}
	}

	@Test
	void pullForgetsDeletedRegions() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 5);
		this.server.regions.remove("bobs");
		assertEquals(RegionTracker.PullState.DONE, this.pull(100, 10));
		assertEquals(Rights.ALLOWED, this.rights(0));
	}

	@Test
	void pullOnlyOfOwnRegions() {
		this.server.cuboid("bobs", 0, "(none)", "Bob", "(none)", -8, 0, -8, 7, 255, 7);
		this.stay(0, 5);
		FakeWorldGuard.Box global = this.server.regions.remove("__global__");
		this.server.regions.clear();
		this.server.cuboid("mine", 0, "(none)", "Tester", "(none)", 100, 0, -8, 120, 255, 7);
		assertEquals(RegionTracker.PullState.DONE, this.pull(0, 5));
		this.server.regions.put("__global__", global);
		assertEquals(Rights.ALLOWED, this.rights(110));
		assertEquals(Rights.DENIED, this.rights(0), "not in the list, but it can still exist");
	}

	@Test
	void pullRefused() {
		this.server.mayList = false;
		this.stay(0, 5);
		assertEquals(RegionTracker.PullState.REFUSED, this.pull(0, 5));
		assertEquals(List.of("rg list"), this.server.commands);
		assertEquals(0, this.shown);
		assertEquals(Rights.ALLOWED, this.rights(0));
	}

	@Test
	void pullStops() {
		for (int i = 0; i < 20; i++) this.server.cuboid("r" + i, 0, "(none)", "Bob", "(none)", i * 100, 0, 0, i * 100 + 20, 255, 20);
		this.stay(-50, 5);
		assertEquals(RegionTracker.PullState.LOOKING_UP, this.pull(-50, 10));
		assertTrue(this.server.commands.size() <= 10);
		assertTrue(this.tracker.stopPull());
		int sent = this.server.commands.size();
		this.stay(-50, 30);
		assertEquals(sent, this.server.commands.size());
		assertEquals(RegionTracker.PullState.STOPPED, this.tracker.pullProgress().state());
		assertFalse(this.tracker.stopPull());

		this.tracker.startPull();
		this.tracker.changeWorld();
		assertEquals(RegionTracker.PullState.STOPPED, this.tracker.pullProgress().state());
	}

	@Test
	void pullWithoutAnswers() {
		RegionTracker mute = new RegionTracker(this.server.commands::add, name -> new RegionMap());
		mute.startPull();
		for (int i = 0; i < 20 * 60; i++) {
			this.now += 50;
			mute.tick(0, 64, 0, this.now, new Settings(Mode.DENY_MESSAGES, 4, 1500, 600_000, 30_000));
		}
		assertEquals(List.of("rg list", "rg list", "rg list"), this.server.commands);
		assertEquals(RegionTracker.PullState.FAILED, mute.pullProgress().state());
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
		this.stay(1, 5);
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
		this.tracker.denied(0, 64, 0, false, this.now, this.settings);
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

	/** Walks while the server only knows where the player was a moment ago, and checks that no region is ever lost. */
	private void walkBehind(int from, int to, int delay) {
		Deque<Integer> path = new ArrayDeque<>();
		int known = this.worlds.get("world").regions().size();
		for (int step = 0; step <= Math.abs(to - from) * 5; step++) {
			int x = from + Integer.signum(to - from) * step / 5;
			path.add(x);
			this.now += 50;
			this.server.position = new int[] {path.size() > delay ? path.poll() : from, 64, 0};
			this.tracker.tick(x, 64, 0, this.now, this.settings);
			while (!this.chat.isEmpty()) this.tracker.message(this.chat.poll().lines().toList(), "world", this.now, this.settings);
			assertEquals(known, this.worlds.get("world").regions().size(), "at " + x);
		}
	}

	@Test
	void savedRegionsSurviveAnswersFromAMomentAgo() {
		this.server.cuboid("city", 0, "(none)", "Bob", "(none)", 0, 0, -8, 60, 255, 7);
		this.server.cuboid("shop", 1, "(none)", "Bob", "(none)", 10, 0, -8, 20, 255, 7);
		this.server.cuboid("mine", 1, "(none)", "Tester", "(none)", 15, 0, -8, 30, 255, 7);
		for (int x : new int[] {-20, 5, 12, 17, 25, 50}) this.stay(x, 100);
		this.settings = new Settings(Mode.COMBINED, 32, 30_000, 600_000, 30_000);
		for (int delay = 0; delay < 8; delay++) {
			RegionMap loaded = new RegionMap();
			loaded.restore(this.worlds.get("world").store());
			assertEquals(4, loaded.regions().size());
			this.worlds.put("world", loaded);
			this.tracker.changeServer(loaded);
			this.now += 100_000_000;
			this.walkBehind(-20, 70, delay);
			this.walkBehind(70, -20, delay);
		}
	}

	/** An answer that took too long must not count for the next question. */
	@Test
	void lateAnswersToOtherQuestions() {
		this.server.cuboid("city", 0, "(none)", "Bob", "(none)", 0, 0, -8, 60, 255, 7);
		this.server.cuboid("shop", 1, "(none)", "Bob", "(none)", 10, 0, -8, 20, 255, 7);
		this.stay(12, 60);
		this.tracker.recheck(12, 64, 0, this.settings);
		List<String> late = new ArrayList<>();
		for (int i = 0; i < 400 && late.isEmpty(); i++) {
			this.now += 50;
			this.tracker.tick(12, 64, 0, this.now, this.settings);
			boolean named = this.server.commands.getLast().equals("rg i shop");
			while (!this.chat.isEmpty()) {
				String text = this.chat.poll();
				if (named) late.add(text);
				else this.tracker.message(text.lines().toList(), "world", this.now, this.settings);
			}
		}
		assertEquals(1, late.size());
		this.tracker.recheck(12, 64, 0, this.settings);
		int asked = this.server.commands.size();
		for (int i = 0; i < 1000 && this.server.commands.size() == asked; i++) {
			this.now += 50;
			this.tracker.tick(12, 64, 0, this.now, this.settings);
		}
		assertEquals("rg i", this.server.commands.getLast());
		this.tracker.message(late.getFirst().lines().toList(), "world", this.now, this.settings);
		assertEquals(3, this.worlds.get("world").regions().size());
		assertTrue(this.tracker.message(this.chat.poll().lines().toList(), "world", this.now, this.settings), "the real answer is still hidden");
	}

	/** Polygons are only known as far as the server told, one wrong answer must not start that again. */
	@Test
	void outlinesSurviveOneWrongAnswer() {
		RegionMap map = new RegionMap();
		map.put(new dev.rightshand.region.Region("poly", dev.rightshand.region.Region.Type.POLYGON, 0, List.of(), Map.of(), dev.rightshand.region.Domain.EMPTY,
				dev.rightshand.region.Domain.EMPTY, 0, 0, 0, 40, 255, 40), this.now);
		map.confirm(5, 64, 5, 4, List.of("poly"), 0, false, this.now);
		map.confirm(35, 64, 35, 4, List.of(), 0, false, this.now);
		int[] before = map.store().getFirst().shape();
		map.confirm(35, 64, 35, 4, List.of("poly"), 0, false, this.now + 1);
		assertTrue(java.util.Arrays.equals(before, map.store().getFirst().shape()));
		map.confirm(35, 64, 35, 4, List.of(), 0, false, this.now + 2);
		assertTrue(java.util.Arrays.equals(before, map.store().getFirst().shape()));
		// Twice in a row means it really changed
		map.confirm(35, 64, 35, 4, List.of("poly"), 0, false, this.now + 3);
		map.confirm(35, 64, 35, 4, List.of("poly"), 0, false, this.now + 4);
		assertTrue(map.at(35, 64, 35, 4, this.now + 4, 1000).regions().contains("poly"));
		assertTrue(!java.util.Arrays.equals(before, map.store().getFirst().shape()));
	}
}
