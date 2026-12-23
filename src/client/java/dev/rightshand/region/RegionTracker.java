package dev.rightshand.region;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Decides when to ask the server, understands what comes back and answers "do I have rights here?".
 * Knows nothing about Minecraft: time, position and messages are handed in.
 */
public final class RegionTracker {
	public enum Mode { COMBINED, COMMAND, DENY_MESSAGES }

	/**
	 * @param step          size in blocks of the cells that are confirmed with one question
	 * @param interval      average time between two commands in ms, a few may follow each other faster
	 * @param maxAge        after this time in ms a known place is checked again
	 * @param denyTime      how long a deny message counts in ms
	 */
	public record Settings(Mode mode, int step, long interval, long maxAge, long denyTime) { }

	private static final long TIMEOUT = 8_000;
	private static final long MAX_BACKOFF = 300_000;
	/** Where regions overlap each has to be looked up, so this many commands may follow each other quickly. Servers kick at more than ten. */
	private static final int BURST = 5;
	private static final long BURST_PAUSE = 250;
	private static final long LATE_WARNING = 2_000;
	/** How long to wait for an answer that is not needed anymore. */
	private static final long LATE_ANSWER = 2_000;
	private static final long CHANGE_TIME = 1_000;
	/** The game allows one command per second in the long run. */
	private static final long PULL_PAUSE = 1_200;
	private static final int DENY_RADIUS = 6;
	private static final long DENY_PAUSE = 60_000;
	/** After this time without moving, known places are not checked again. */
	private static final long IDLE = 60_000;
	/** In blocks per second, faster than any way of walking. Then it is not worth asking what is there. */
	private static final int PASSING_BY = 12;
	private static final long SPEED_TIME = 1_000;
	private static final Pattern REGION_CHANGE = Pattern.compile(
			"(?:worldguard:)?(?:rg|region|regions) (?!i |i$|info|list|select|sel|s |s$|tp|teleport|wand|help)\\w+.*");
	private static final Pattern OWN_INFO_COMMAND = Pattern.compile("(?:worldguard:)?(?:rg|region|regions) (?:i|info)");

	/**
	 * @param id   null when asking about the player's position or for the list
	 * @param page of the list, otherwise 0
	 */
	private record Question(String id, int page, int x, int y, int z, long sent, boolean silent) { }

	/** @param millis about how long it still takes */
	public record PullProgress(PullState state, int done, int total, long millis) { }

	public enum PullState { LISTING, LOOKING_UP, DONE, REFUSED, FAILED, STOPPED }

	private record DenySpot(int x, int y, int z, long time) { }

	private final Consumer<String> sender;
	private final Function<String, RegionMap> worlds;
	private final InfoParser parser = new InfoParser();

	private RegionMap map = new RegionMap();
	private String world;
	/** Probably the map of this world, only read until the server tells the name. */
	private RegionMap guess;
	private Question pending;
	/** Sent just before entering this world. The answer can be about either world, so it is only hidden. */
	private Question late;
	/** The server moved the player since the pending question was sent. */
	private boolean moved;
	/** The region of the last question that got no answer in time. If it still comes, it is not about the next question. */
	private String overdue;
	/** Whether the last question was about a place and not about a region. */
	private boolean askedHere;
	private boolean noRegionsHere;
	private DenySpot denied;
	private long nextSend;
	/** When the allowance of quick commands is full again. */
	private long rested;
	private long lastSilentAnswer = Long.MIN_VALUE / 2;
	private int failures;
	/** Whether the first answer in this world still has to prove that what is remembered is right. */
	private boolean unproven;
	private boolean unsupported;
	/** Fetches all regions if the player wants that, or null. */
	private RegionPull pull;
	private long nextPull;
	/** Where the player was at the last tick. */
	private int[] position;
	private long lastMove;
	/** Where the player was when the speed was last measured. */
	private int[] measured;
	private long measuredAt;
	private boolean passingBy;

	/**
	 * @param sender sends a command, given without slash
	 * @param worlds finds the stored map of a world by the name the server uses for it
	 */
	public RegionTracker(Consumer<String> sender, Function<String, RegionMap> worlds) {
		this.sender = sender;
		this.worlds = worlds;
	}

	/** The player entered another world. Which one is learned from the first reply. */
	public void changeWorld() {
		this.changeWorld(null);
	}

	/** @param guess the stored map this world probably has, or null */
	public void changeWorld(RegionMap guess) {
		if (this.pull != null) this.pull.end(RegionPull.State.STOPPED);
		this.guess = guess;
		this.map = new RegionMap();
		this.world = null;
		if (this.pending != null && this.pending.silent) this.late = this.pending;
		this.pending = null;
		this.denied = null;
		this.overdue = null;
		this.failures = 0;
		this.nextSend = 0;
		this.unproven = true;
		this.measured = null;
		this.parser.reset();
	}

	/** The player joined a server. */
	public void changeServer(RegionMap guess) {
		this.changeWorld(guess);
		this.late = null;
		this.unsupported = false;
		this.rested = 0;
	}

	/**
	 * The server moved the player. A pending answer may be about the new spot instead of the one we asked
	 * from, and would file the wrong regions there. The new position always reaches us before that answer.
	 */
	public void teleported() {
		this.moved = true;
		this.measured = null;
	}

	/** Asks the server about the current spot as soon as possible. The old answer counts until the new one is here. */
	public void recheck(int x, int y, int z, Settings settings) {
		this.map.expire(x, y, z, settings.step);
		this.failures = 0;
		this.nextSend = 0;
		this.unsupported = false;
	}

	/** Sends at most one command, and only if something about this spot is not known yet. */
	public void tick(int x, int y, int z, long now, Settings settings) {
		this.measure(x, y, z, now);
		if (this.late != null) {
			if (now - this.late.sent < LATE_ANSWER) return;
			this.late = null;
			this.parser.reset();
		}
		if (this.pending != null) {
			if (now - this.pending.sent < TIMEOUT) return;
			boolean pulled = this.isPulled(this.pending);
			this.overdue = this.pending.id;
			this.pending = null;
			this.parser.reset();
			if (pulled) {
				this.pull.timedOut();
				return;
			}
			this.failures++;
			this.nextSend = now + Math.min(MAX_BACKOFF, settings.interval << Math.min(this.failures, 12));
		}
		if (this.isPulling() && now >= this.nextPull) {
			this.nextPull = now + PULL_PAUSE;
			this.sendPull(x, y, z, now);
			return;
		}
		if (settings.mode == Mode.DENY_MESSAGES || this.unsupported || now < this.nextSend) return;

		long maxAge = now - this.lastMove > IDLE ? RegionMap.ONLY_REQUESTED : settings.maxAge;
		RegionMap.Spot spot = this.map.at(x, y, z, settings.step, now, maxAge);
		boolean askHere = !this.passingBy && (!spot.confirmed() || spot.stale());
		// Look up every region that was named, also after walking on. New places get their turn in between, they are gone otherwise.
		String named = this.map.nextNamed();
		if (named != null && (!askHere || this.askedHere)) {
			this.ask(named, x, y, z, now, settings);
		} else if (askHere) {
			this.ask(null, x, y, z, now, settings);
		} else if (!spot.refused() && !this.passingBy) {
			String missing = this.map.missing(spot.regions(), now, maxAge);
			if (missing != null) this.ask(missing, x, y, z, now, settings);
		}
	}

	/** Fetches every region of this world, which takes about a second for each. */
	public void startPull() {
		this.pull = new RegionPull();
		this.unsupported = false;
	}

	/** @return whether there was something to stop */
	public boolean stopPull() {
		if (!this.isPulling()) return false;
		this.pull.end(RegionPull.State.STOPPED);
		return true;
	}

	public boolean isPulling() {
		return this.pull != null && this.pull.isRunning();
	}

	/** How far it is. The end is only told once, afterwards this is null. */
	public PullProgress pullProgress() {
		RegionPull pull = this.pull;
		if (pull == null) return null;
		if (!pull.isRunning()) this.pull = null;
		return new PullProgress(PullState.valueOf(pull.state().name()), pull.done(), pull.total(), pull.remaining() * PULL_PAUSE);
	}

	private void sendPull(int x, int y, int z, long now) {
		String id = this.pull.next();
		int page = id == null ? this.pull.page() : 0;
		this.pending = new Question(id, page, x, y, z, now, true);
		this.parser.reset();
		this.sender.accept(id != null ? "rg i " + id : page == 1 ? "rg list" : "rg list " + page);
	}

	private boolean isPulled(Question question) {
		return this.isPulling() && (question.page > 0 || question.id != null && question.id.equals(this.pull.next()));
	}

	/** @return whether the message belongs to the list */
	private boolean acceptList(List<String> lines, String worldName, long now, Settings settings) {
		RegionPull pull = this.pull;
		if (pull == null) {
			this.pending = null;
			return false;
		}
		int page = pull.page();
		if (pull.list(lines, this.map, now, settings.maxAge)) {
			if (worldName != null) this.enterWorld(worldName);
			if (pull.page() != page || pull.state() != RegionPull.State.LISTING) {
				this.pending = null;
				this.finishPull(now);
			}
			return true;
		}
		for (String line : lines) {
			if (line.contains("Failed to fetch region list")) {
				pull.end(RegionPull.State.FAILED);
			} else if (this.parser.accept(line) instanceof InfoParser.Refused || this.parser.accept(line) instanceof InfoParser.UnknownCommand) {
				pull.end(RegionPull.State.REFUSED);
			} else {
				continue;
			}
			this.pending = null;
			return true;
		}
		return false;
	}

	private void finishPull(long now) {
		if (this.pull.state() != RegionPull.State.DONE) return;
		// Without this one the server only listed the regions of the player
		if (this.pull.names().contains(Region.GLOBAL_ID) && this.map.knows(this.pull.names())) this.map.complete(this.pull.names(), now);
	}

	private void measure(int x, int y, int z, long now) {
		int[] here = {x, y, z};
		if (!Arrays.equals(here, this.position)) {
			this.position = here;
			this.lastMove = now;
		}
		if (this.measured == null) {
			this.passingBy = false;
		} else if (now - this.measuredAt < SPEED_TIME) {
			return;
		} else {
			double distance = Math.hypot(x - this.measured[0], z - this.measured[2]);
			this.passingBy = distance * 1000 > PASSING_BY * (double) (now - this.measuredAt);
		}
		this.measured = here;
		this.measuredAt = now;
	}

	private void ask(String id, int x, int y, int z, long now, Settings settings) {
		this.pending = new Question(id, 0, x, y, z, now, true);
		this.askedHere = id == null;
		this.moved = false;
		this.noRegionsHere = false;
		this.parser.reset();
		// Less if the pause was longer before
		this.rested = Math.min(Math.max(this.rested, now), now + BURST * settings.interval) + settings.interval;
		this.nextSend = Math.max(now + Math.min(BURST_PAUSE, settings.interval), this.rested - (BURST - 1) * settings.interval);
		this.sender.accept(id == null ? "rg i" : "rg i " + id);
	}

	/** The player typed a command. A manual {@code /rg i} teaches us as well, but its reply stays visible. */
	public void playerCommand(String command, int x, int y, int z, long now) {
		if (REGION_CHANGE.matcher(command.trim()).matches()) {
			this.map.expireAll();
			// The server needs a moment to carry it out
			this.nextSend = Math.max(this.nextSend, now + CHANGE_TIME);
			return;
		}
		if (!OWN_INFO_COMMAND.matcher(command.trim()).matches()) return;
		if (this.pending != null) {
			this.pending = new Question(this.pending.id, this.pending.page, this.pending.x, this.pending.y, this.pending.z, this.pending.sent, false);
		} else {
			this.pending = new Question(null, 0, x, y, z, now, false);
			this.moved = false;
			this.noRegionsHere = false;
			this.parser.reset();
		}
	}

	/**
	 * @param worldName the world name found in the message, or null
	 * @return true if the message answers a question of the mod and should not be shown
	 */
	public boolean message(List<String> lines, String worldName, long now, Settings settings) {
		boolean silent = this.pending != null && this.pending.silent;
		if (this.late != null) return this.hideLate(lines, now);
		if (this.pending != null && this.pending.page > 0) return this.acceptList(lines, worldName, now, settings);
		boolean understood = false;
		boolean worldKnown = false;

		for (String line : lines) {
			InfoParser.Event event = this.parser.accept(line);
			if (event == null) continue;
			understood = true;
			if (!worldKnown && worldName != null
					&& (event instanceof InfoParser.Info || event instanceof InfoParser.Several)) {
				this.enterWorld(worldName);
				worldKnown = true;
			}
			this.handle(event, now, settings);
		}

		if (understood && silent) {
			this.lastSilentAnswer = now;
			return true;
		}
		return now - this.lastSilentAnswer < LATE_WARNING && lines.getFirst().contains("Warning! This region overlaps vanilla's spawn");
	}

	private boolean hideLate(List<String> lines, long now) {
		if (this.late.page > 0 && new RegionPull().list(lines, new RegionMap(), now, 0)) {
			this.late = null;
			return true;
		}
		boolean understood = false;
		for (String line : lines) {
			InfoParser.Event event = this.parser.accept(line);
			if (event == null) continue;
			understood = true;
			// These two are followed by more
			if (event instanceof InfoParser.Ignored || event instanceof InfoParser.NoRegions || event instanceof InfoParser.Several) continue;
			this.late = null;
			this.parser.reset();
			this.lastSilentAnswer = now;
			break;
		}
		return understood;
	}

	private void handle(InfoParser.Event event, long now, Settings settings) {
		Question question = this.pending;
		boolean here = question != null && question.id == null;
		if (event instanceof InfoParser.Info(Region region)) {
			if (here && region.id().equalsIgnoreCase(this.overdue)) {
				this.overdue = null;
				this.map.put(region, now);
				return;
			}
			if (here) this.prove(question, region.isGlobal() ? List.of() : List.of(region.id()));
			this.map.put(region, now);
		}
		if (question == null) return;

		switch (event) {
			case InfoParser.Info(Region region) -> {
				if (here) {
					this.confirm(question, region.isGlobal() ? List.of() : List.of(region.id()), 0, false, now, settings);
				} else if (!region.id().equalsIgnoreCase(question.id)) {
					return;
				}
				this.done(now);
			}
			case InfoParser.NoRegions() -> {
				if (here) {
					this.confirm(question, List.of(), 0, false, now, settings);
					this.noRegionsHere = true;
				}
			}
			case InfoParser.Several(List<String> ids, int hidden) -> {
				if (here && hidden == 0) this.prove(question, ids);
				if (here) this.confirm(question, ids, hidden, false, now, settings);
			}
			case InfoParser.SeveralEnd() -> this.done(now);
			case InfoParser.Refused() -> {
				if (!here) {
					this.map.markUnavailable(question.id);
				} else if (this.noRegionsHere) {
					this.map.markUnavailable(Region.GLOBAL_ID);
				} else {
					this.confirm(question, List.of(), 0, true, now, settings);
				}
				this.done(now);
			}
			case InfoParser.NotFound() -> {
				if (!here) {
					this.map.removeEverywhere(question.id);
					if (this.map.isNeeded(question.id)) this.map.markUnavailable(question.id);
				}
				this.done(now);
			}
			case InfoParser.UnknownCommand() -> {
				if (question.silent) this.unsupported = true;
				this.done(now);
			}
			case InfoParser.Ignored() -> { }
		}
	}

	/** If the first answer in this world is not what is remembered, everything is checked again. */
	private void prove(Question question, List<String> ids) {
		if (!this.unproven || this.moved) return;
		this.unproven = false;
		if (!this.map.agrees(question.x, question.y, question.z, ids)) this.map.expireAll();
	}

	private void confirm(Question question, List<String> ids, int hidden, boolean refused, long now, Settings settings) {
		if (this.moved) return;
		this.map.confirm(question.x, question.y, question.z, settings.step, ids, hidden, refused, now);
	}

	private void done(long now) {
		if (this.isPulled(this.pending)) {
			this.pull.answered(this.pending.id);
			this.finishPull(now);
		}
		this.pending = null;
		this.failures = 0;
	}

	private void enterWorld(String name) {
		if (name.equals(this.world)) return;
		RegionMap stored = this.worlds.apply(name);
		// Keep what was learned before the name was known
		if (this.world == null) stored.absorb(this.map);
		this.world = name;
		this.map = stored;
	}

	/** The server refused an action of the player. @param expected whether missing rights were known already */
	public void denied(int x, int y, int z, boolean expected, long now, Settings settings) {
		if (settings.mode == Mode.COMMAND) return;
		// Something may have changed since we asked, but do not ask again on every click
		if (!expected && (this.denied == null || now - this.denied.time > DENY_PAUSE)) this.map.forget(x, y, z, settings.step);
		this.denied = new DenySpot(x, y, z, now);
	}

	public Rights rights(int x, int y, int z, long now, PlayerIdentity player, Right right, Settings settings) {
		RegionMap.Spot spot = this.map.at(x, y, z, settings.step, now, settings.maxAge);
		Rights rights = spot.refused()
				? Rights.DENIED
				: this.map.rights(spot.regions(), player, right);
		if (spot.confirmed() && !spot.incomplete() && rights != Rights.UNKNOWN && this.map.knows(spot.regions())) return rights;
		if (!spot.confirmed() && this.world == null && this.guess != null && settings.mode != Mode.DENY_MESSAGES) {
			Rights guessed = this.guess.rights(this.guess.at(x, y, z, settings.step, now, settings.maxAge).regions(), player, right);
			if (guessed != Rights.UNKNOWN) rights = guessed;
		}
		return this.isNearDenied(x, y, z, now, settings) ? Rights.DENIED : rights;
	}

	/** Whether another player surely has no rights somewhere. Nothing is asked to find out. */
	public boolean denies(int x, int y, int z, long now, PlayerIdentity other, Right right, Settings settings) {
		RegionMap.Spot spot = this.map.at(x, y, z, settings.step, now, settings.maxAge);
		return spot.confirmed() && !spot.refused() && !spot.incomplete() && this.map.denies(spot.regions(), other, right, true);
	}

	private boolean isNearDenied(int x, int y, int z, long now, Settings settings) {
		DenySpot spot = this.denied;
		return settings.mode != Mode.COMMAND && spot != null && now - spot.time < settings.denyTime
				&& Math.abs(spot.x - x) <= DENY_RADIUS && Math.abs(spot.y - y) <= DENY_RADIUS && Math.abs(spot.z - z) <= DENY_RADIUS;
	}

	public RegionMap map() {
		return this.map;
	}

	/** Every border that is known here, also from the last visit while the server has not told the world yet. */
	public RegionMap areas() {
		return this.world == null && this.guess != null ? this.guess : this.map;
	}
}
