package dev.rightshand.region;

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
	private static final long CHANGE_TIME = 1_000;
	private static final int DENY_RADIUS = 6;
	private static final Pattern REGION_CHANGE = Pattern.compile(
			"(?:worldguard:)?(?:rg|region|regions) (?!i |i$|info|list|select|sel|s |s$|tp|teleport|wand|help)\\w+.*");
	private static final Pattern OWN_INFO_COMMAND = Pattern.compile("(?:worldguard:)?(?:rg|region|regions) (?:i|info)");

	/** @param id null when asking about the player's position */
	private record Question(String id, int x, int y, int z, long sent, boolean silent) { }

	private record DenySpot(int x, int y, int z, long time) { }

	private final Consumer<String> sender;
	private final Function<String, RegionMap> worlds;
	private final InfoParser parser = new InfoParser();

	private RegionMap map = new RegionMap();
	private String world;
	/** Probably the map of this world, only read until the server tells the name. */
	private RegionMap guess;
	private Question pending;
	/** The server moved the player since the pending question was sent. */
	private boolean moved;
	/** Whether the last question was about a place and not about a region. */
	private boolean askedHere;
	private boolean noRegionsHere;
	private DenySpot denied;
	private long nextSend;
	/** When the allowance of quick commands is full again. */
	private long rested;
	private long lastSilentAnswer = Long.MIN_VALUE / 2;
	private int failures;
	private boolean unsupported;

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
		this.guess = guess;
		this.map = new RegionMap();
		this.world = null;
		this.pending = null;
		this.denied = null;
		this.failures = 0;
		this.nextSend = 0;
		this.parser.reset();
	}

	/** The player joined a server. */
	public void changeServer(RegionMap guess) {
		this.changeWorld(guess);
		this.unsupported = false;
	}

	/**
	 * The server moved the player. A pending answer may be about the new spot instead of the one we asked
	 * from, and would file the wrong regions there. The new position always reaches us before that answer.
	 */
	public void teleported() {
		this.moved = true;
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
		if (this.pending != null) {
			if (now - this.pending.sent < TIMEOUT) return;
			this.pending = null;
			this.parser.reset();
			this.failures++;
			this.nextSend = now + Math.min(MAX_BACKOFF, settings.interval << Math.min(this.failures, 12));
		}
		if (settings.mode == Mode.DENY_MESSAGES || this.unsupported || now < this.nextSend) return;

		RegionMap.Spot spot = this.map.at(x, y, z, settings.step, now, settings.maxAge);
		boolean askHere = !spot.confirmed() || spot.stale();
		// Look up every region that was named, also after walking on. New places get their turn in between, they are gone otherwise.
		String named = this.map.nextNamed();
		if (named != null && (!askHere || this.askedHere)) {
			this.ask(named, x, y, z, now, settings);
		} else if (askHere) {
			this.ask(null, x, y, z, now, settings);
		} else if (!spot.refused()) {
			String missing = this.map.missing(spot.regions(), now, settings.maxAge);
			if (missing != null) this.ask(missing, x, y, z, now, settings);
		}
	}

	private void ask(String id, int x, int y, int z, long now, Settings settings) {
		this.pending = new Question(id, x, y, z, now, true);
		this.askedHere = id == null;
		this.moved = false;
		this.noRegionsHere = false;
		this.parser.reset();
		this.rested = Math.max(this.rested, now) + settings.interval;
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
			this.pending = new Question(this.pending.id, this.pending.x, this.pending.y, this.pending.z, this.pending.sent, false);
		} else {
			this.pending = new Question(null, x, y, z, now, false);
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

	private void handle(InfoParser.Event event, long now, Settings settings) {
		if (event instanceof InfoParser.Info(Region region)) this.map.put(region, now);

		Question question = this.pending;
		if (question == null) return;
		boolean here = question.id == null;

		switch (event) {
			case InfoParser.Info(Region region) -> {
				if (here) {
					this.confirm(question, region.isGlobal() ? List.of() : List.of(region.id()), 0, false, now, settings);
				} else if (!region.id().equalsIgnoreCase(question.id)) {
					return;
				}
				this.done();
			}
			case InfoParser.NoRegions() -> {
				if (here) {
					this.confirm(question, List.of(), 0, false, now, settings);
					this.noRegionsHere = true;
				}
			}
			case InfoParser.Several(List<String> ids, int hidden) -> {
				if (here) this.confirm(question, ids, hidden, false, now, settings);
			}
			case InfoParser.SeveralEnd() -> this.done();
			case InfoParser.Refused() -> {
				if (!here) {
					this.map.markUnavailable(question.id);
				} else if (this.noRegionsHere) {
					this.map.markUnavailable(Region.GLOBAL_ID);
				} else {
					this.confirm(question, List.of(), 0, true, now, settings);
				}
				this.done();
			}
			case InfoParser.NotFound() -> {
				if (!here) {
					this.map.removeEverywhere(question.id);
					if (this.map.isNeeded(question.id)) this.map.markUnavailable(question.id);
				}
				this.done();
			}
			case InfoParser.UnknownCommand() -> {
				if (question.silent) this.unsupported = true;
				this.done();
			}
			case InfoParser.Ignored() -> { }
		}
	}

	private void confirm(Question question, List<String> ids, int hidden, boolean refused, long now, Settings settings) {
		if (this.moved) return;
		this.map.confirm(question.x, question.y, question.z, settings.step, ids, hidden, refused, now);
	}

	private void done() {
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

	/** The server refused an action of the player. */
	public void denied(int x, int y, int z, long now, Settings settings) {
		if (settings.mode == Mode.COMMAND) return;
		// Something may have changed since we asked, but do not ask again on every click
		if (this.denied == null || now - this.denied.time > 10_000) this.map.forget(x, y, z, settings.step);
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
