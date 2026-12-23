package dev.rightshand.region;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The locally stored regions of one world.
 *
 * <p>Region borders alone are not enough: a spot inside a known region can also be part of a region
 * nobody asked about yet. So the world is split into small cells, and a cell counts as confirmed once
 * the server was asked anywhere inside it. Crossing a known border needs no question at all, walking
 * into an unconfirmed cell needs one.
 */
public final class RegionMap {
	private static final int MAX_CELLS = 20_000;
	/** Only the bounding box of polygons is known, so they are confirmed in finer steps. */
	private static final int POLYGON_STEP = 2;
	private static final long LONG_AGO = Long.MIN_VALUE / 2;
	private static final int MAX_CHANGES = 256;
	/** As the maximum age: only what the player wants to have checked again is outdated. */
	static final long ONLY_REQUESTED = Long.MAX_VALUE;
	/** Older answers are not worth keeping on disk. */
	private static final long KEEP = 24 * 60 * 60_000L;

	/**
	 * When the server last told something.
	 *
	 * @param same how often in a row it told the same again. The more often, the later it is asked the next time
	 */
	public record Checked(long time, int same) {
		private static final Checked OUTDATED = new Checked(LONG_AGO, 0);
		private static final int MAX_SAME = 3;
		/** Answers right after each other prove nothing. */
		private static final long GAP = 60_000;

		private boolean isStale(long now, long maxAge) {
			if (maxAge == ONLY_REQUESTED) return this.time == LONG_AGO;
			return now - this.time > maxAge << this.same;
		}

		private static Checked again(Checked before, long now) {
			if (before == null || before.time == LONG_AGO) return new Checked(now, 0);
			return new Checked(now, now - before.time > GAP ? Math.min(before.same + 1, MAX_SAME) : before.same);
		}

		private Checked moved(long time) {
			return this.time == LONG_AGO ? this : new Checked(this.time + time, this.same);
		}
	}

	/** What the server said about one spot. */
	private record Sample(int x, int y, int z, Set<String> ids, int hidden, boolean refused, Checked checked) {
		/** Whether the server does not tell what is there. */
		private boolean secret() {
			return this.refused || this.ids.isEmpty() && this.hidden > 0;
		}

		private boolean isComplete() {
			return !this.refused && this.hidden == 0;
		}

		private Sample outdated() {
			return new Sample(this.x, this.y, this.z, this.ids, this.hidden, this.refused, Checked.OUTDATED);
		}
	}

	private record Cell(int size, int x, int y, int z) { }

	/** The box in which something changed. */
	private record Change(int version, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
		private boolean touches(int x, int y, int z, int size) {
			return this.maxX >= x && this.minX < x + size && this.maxY >= y && this.minY < y + size && this.maxZ >= z && this.minZ < z + size;
		}
	}

	/**
	 * @param regions   ids of the regions at the spot
	 * @param confirmed whether the server was asked close by, otherwise only the known borders were used
	 * @param stale     confirmed, but long ago
	 * @param refused   the server does not tell what is here
	 * @param incomplete there are more regions, but the server does not name them
	 */
	public record Spot(Set<String> regions, boolean confirmed, boolean stale, boolean refused, boolean incomplete) { }

	private final Map<String, Region> regions = new HashMap<>();
	private final RegionIndex index = new RegionIndex();
	private final Map<String, Checked> updated = new HashMap<>();
	private final Map<Cell, List<Sample>> cells = new HashMap<>();
	private final Set<String> unavailable = new HashSet<>();
	/** Regions to look up by name: named by the server where several overlap, or changed since we stored them. */
	private final Set<String> named = new LinkedHashSet<>();
	/**
	 * Regions that an answer did not name although their borders say so, and how often in a row. One such answer proves nothing:
	 * it can be about where the player was a moment before. So they are looked up by name, and stay until that tells more.
	 */
	private final Map<String, Integer> doubts = new HashMap<>();
	/** The outlines of the polygons, as far as they are known. */
	private final Map<String, PolygonShape> shapes = new HashMap<>();
	/** When every region of the world was fetched, or null. Then nobody has to ask whether there is one more somewhere. */
	private Checked complete;
	/** Whether the player may build everywhere, only the server plugin tells this. */
	private boolean bypass;
	private int version;
	private int areaVersion;
	/** The latest changes of the known areas, oldest first. */
	private final Deque<Change> changes = new ArrayDeque<>();
	/** What changed until this version is not known in detail. */
	private int changesSince;

	public Spot at(int x, int y, int z, int step, long now, long maxAge) {
		List<Region> close = this.index.at(x, y, z);
		Set<String> cuboids = new LinkedHashSet<>();
		boolean nearPolygon = collect(close, cuboids);
		Sample sample = this.find(this.cells.get(cell(x, y, z, step, nearPolygon)), cuboids);

		Set<String> here = cuboids;
		for (Region region : close) {
			if (region.type() == Region.Type.POLYGON && this.shape(region.id()).contains(x, z)) here.add(region.id());
		}
		if (sample == null) {
			// The outline of a polygon still has to be found out
			boolean known = !nearPolygon && this.complete != null && !this.complete.isStale(now, maxAge);
			return new Spot(here, known, false, false, false);
		}
		// Regions that are only known by name
		for (String id : sample.ids) if (!this.regions.containsKey(id)) here.add(id);
		return new Spot(here, true, sample.checked.isStale(now, maxAge), sample.secret(), sample.hidden > 0);
	}

	PolygonShape shape(String id) {
		return this.shapes.computeIfAbsent(id, key -> new PolygonShape());
	}

	/** Whether the player is owner or member of the region or one of its parents. */
	boolean belongsTo(Region region, PlayerIdentity player) {
		if (region.isGlobal()) return false;
		if (region.owners().contains(player) || region.members().contains(player)) return true;
		for (String id : region.parents()) {
			Region parent = this.regions.get(id);
			if (parent != null && (parent.owners().contains(player) || parent.members().contains(player))) return true;
		}
		return false;
	}

	/** Whether an answer still holds for a spot that is covered by these cuboids: no known border lies between. */
	private boolean fits(Sample sample, Set<String> cuboids) {
		if (!sample.ids.containsAll(cuboids)) return false;
		for (String id : sample.ids) {
			Region region = this.regions.get(id);
			if (region != null && region.type() == Region.Type.CUBOID && !cuboids.contains(id)) return false;
		}
		return true;
	}

	/** Stores the server's answer for a spot. Known regions that contradict it have to be looked up again. */
	public void confirm(int x, int y, int z, int step, Collection<String> ids, int hidden, boolean refused, long now) {
		Set<String> cuboids = new LinkedHashSet<>();
		boolean nearPolygon = this.collect(x, y, z, cuboids);
		Set<String> here = new LinkedHashSet<>(ids);

		if (refused || hidden > 0) {
			// Not the full truth, so keep what we know
			here.addAll(cuboids);
		} else {
			for (String id : List.copyOf(cuboids)) {
				if (here.contains(id)) {
					this.doubts.remove(id);
				} else if (this.doubts.merge(id, 1, Integer::sum) > 1 && this.unavailable.contains(id)) {
					// Deleted or resized, and there is no other way to find out
					this.remove(id);
					cuboids.remove(id);
				}
			}
		}
		if (!this.learnShapes(x, y, z, here, !refused && hidden == 0)) {
			// Not certain enough to keep it, so this spot is asked again
			this.version++;
			return;
		}

		for (String id : ids) {
			Region region = this.regions.get(id);
			boolean grown = region != null && !region.isGlobal() && !region.boundsContain(x, y, z);
			if (grown || !this.knows(List.of(id))) this.named.add(id);
		}
		if (this.cells.size() >= MAX_CELLS) {
			this.cells.clear();
			this.changedEverywhere();
		}
		List<Sample> samples = this.cells.computeIfAbsent(cell(x, y, z, step, nearPolygon), key -> new ArrayList<>(1));
		boolean wasSecret = samples.stream().anyMatch(Sample::secret);
		Checked before = samples.stream().filter(sample -> sample.ids.equals(here) && sample.hidden == hidden && sample.refused == refused)
				.map(Sample::checked).findFirst().orElse(null);
		samples.removeIf(sample -> this.fits(sample, cuboids) || sample.ids.equals(here) || !this.regions.keySet().containsAll(sample.ids));
		Sample sample = new Sample(x, y, z, here, hidden, refused, Checked.again(before, now));
		samples.add(sample);
		if (wasSecret || sample.secret()) this.changedCell(x, y, z, step);
		this.version++;
	}

	/** @return false if the answer does not fit to what is known about a polygon, and is the first one like that */
	private boolean learnShapes(int x, int y, int z, Set<String> here, boolean complete) {
		List<Region> polygons = this.index.at(x, y, z).stream()
				.filter(region -> region.type() == Region.Type.POLYGON && (complete || here.contains(region.id()))).toList();
		boolean certain = true;
		for (Region region : polygons) {
			if (!this.shape(region.id()).contradicts(x, z, here.contains(region.id()))) {
				this.doubts.remove(region.id());
			} else if (this.doubts.merge(region.id(), 1, Integer::sum) < 2) {
				certain = false;
			} else {
				// Changed or deleted, so none of the old answers can be trusted
				this.doubts.remove(region.id());
				this.shapes.put(region.id(), new PolygonShape());
				this.named.add(region.id());
			}
		}
		if (!certain) return false;
		for (Region region : polygons) {
			if (this.shape(region.id()).learn(x, z, here.contains(region.id()))) this.changedInside(region);
		}
		return true;
	}

	/** Whether an answer of the server is what the known borders say. Nothing is learned from it. */
	boolean agrees(int x, int y, int z, Collection<String> ids) {
		Set<String> cuboids = new HashSet<>();
		this.collect(x, y, z, cuboids);
		if (!ids.containsAll(cuboids)) return false;
		for (String id : ids) {
			Region region = this.regions.get(id);
			if (region == null || !region.isGlobal() && !region.boundsContain(x, y, z)) return false;
		}
		return true;
	}

	/** Every region of the world was looked up. @param names all there are */
	void complete(Set<String> names, long now) {
		for (String id : List.copyOf(this.regions.keySet())) if (!names.contains(id)) this.removeEverywhere(id);
		// New regions are rare
		this.complete = new Checked(now, Checked.MAX_SAME);
		this.version++;
	}

	/** Asks the server again about this spot and its regions, but keeps the old answers until then. */
	public void expire(int x, int y, int z, int step) {
		this.complete = null;
		Set<String> ids = new HashSet<>();
		this.collect(x, y, z, ids);
		for (boolean polygon : new boolean[] {false, true}) {
			List<Sample> samples = this.cells.get(cell(x, y, z, step, polygon));
			if (samples == null) continue;
			samples.replaceAll(Sample::outdated);
			samples.forEach(sample -> ids.addAll(sample.ids));
		}
		ids.add(Region.GLOBAL_ID);
		for (String id : List.copyOf(ids)) {
			Region region = this.regions.get(id);
			if (region != null) ids.addAll(region.parents());
		}
		ids.forEach(id -> this.updated.replace(id, Checked.OUTDATED));
		this.unavailable.removeAll(ids);
		this.version++;
	}

	/** Checks every region and every place again when the player gets there, but keeps the old answers until then. */
	public void expireAll() {
		this.complete = null;
		this.updated.replaceAll((id, checked) -> Checked.OUTDATED);
		for (List<Sample> samples : this.cells.values()) {
			samples.replaceAll(Sample::outdated);
		}
		this.unavailable.clear();
		this.version++;
	}

	/** Drops the answer for this spot, so only the known borders count until the server is asked again. */
	public void forget(int x, int y, int z, int step) {
		this.complete = null;
		for (boolean polygon : new boolean[] {false, true}) {
			List<Sample> samples = this.cells.remove(cell(x, y, z, step, polygon));
			if (samples != null && samples.stream().anyMatch(Sample::secret)) this.changedCell(x, y, z, step);
		}
		this.version++;
	}

	public void put(Region region, long now) {
		Region old = this.store(region);
		this.updated.put(region.id(), Checked.again(region.equals(old) ? this.updated.get(region.id()) : null, now));
		this.unavailable.remove(region.id());
		this.named.remove(region.id());
		if (region.type() != Region.Type.POLYGON) this.doubts.remove(region.id());
		if (region.equals(old)) return;
		if (region.type() == Region.Type.POLYGON && (old == null || !sameBounds(region, old))) this.startShape(region);
		if (old != null) this.changed(old);
		this.changed(region);
	}

	/** @param corners x and z of every corner of a polygon, otherwise null */
	public record ExactRegion(Region region, int[] corners) { }

	/** Takes over what the server plugin tells. Unlike the answers to commands this is complete, so nothing is left to ask. */
	public void update(Collection<ExactRegion> changed, Collection<String> removed, boolean bypass) {
		boolean many = this.bypass != bypass || changed.size() + removed.size() > MAX_CHANGES / 4;
		this.bypass = bypass;
		if (many) this.changedEverywhere();
		for (String id : removed) {
			this.shapes.remove(id);
			Region old = this.regions.remove(id);
			if (old == null) continue;
			this.index.remove(old);
			if (!many) this.changed(old);
		}
		for (ExactRegion exact : changed) {
			Region region = exact.region();
			Region old = this.store(region);
			this.shapes.remove(region.id());
			if (exact.corners() != null) this.shapes.put(region.id(), PolygonShape.exact(exact.corners()));
			if (many) continue;
			if (old != null) this.changed(old);
			this.changed(region);
		}
	}

	/**
	 * A region that is marked for the player.
	 *
	 * @param kind {@link RightsGrid#OTHER} or {@link RightsGrid#OWN}
	 */
	public record Marked(Region region, int kind) { }

	/**
	 * The regions that touch a square, except for the global one.
	 *
	 * @param kinds   the kinds to look for
	 * @param colored whether each region has its own color. Otherwise only those count where rights are missing or that belong to the player
	 */
	public List<Marked> marked(int x, int z, int size, PlayerIdentity player, Right right, int kinds, boolean colored) {
		List<Region> regions = new ArrayList<>();
		this.regionsInColumns(x, z, size, regions);
		// The order must not change by itself, it decides what is drawn on top
		regions.sort(Comparator.comparing(Region::id));
		List<Marked> marked = new ArrayList<>();
		for (Region region : regions) {
			boolean own = this.belongsTo(region, player);
			boolean other = colored ? !own : (kinds & RightsGrid.OTHER) != 0 && this.rights(List.of(region.id()), player, right) == Rights.DENIED;
			int kind = other ? RightsGrid.OTHER : own ? RightsGrid.OWN : 0;
			if ((kind & kinds) != 0) marked.add(new Marked(region, kind));
		}
		return marked;
	}

	/** Changes when a region gets another outline. */
	public int outlineVersion(Region region) {
		return region.hashCode() * 31 + (region.type() == Region.Type.POLYGON ? Arrays.hashCode(this.shape(region.id()).numbers()) : 0);
	}

	/** Notes what is known right now. For polygons the rest takes longer, and can happen in another thread. */
	public Supplier<Outline> outline(Region region) {
		PolygonShape shape = region.type() == Region.Type.POLYGON ? this.shape(region.id()).copy() : null;
		return () -> Outline.of(region, shape);
	}

	/** The regions at a spot, only by the known borders. */
	Set<String> known(int x, int y, int z) {
		Set<String> here = new LinkedHashSet<>();
		for (Region region : this.index.at(x, y, z)) {
			if (region.type() != Region.Type.POLYGON || this.shape(region.id()).contains(x, z)) here.add(region.id());
		}
		return here;
	}

	/** @return the region that had this name before, or null */
	private Region store(Region region) {
		Region old = this.regions.put(region.id(), region);
		if (old != null) this.index.remove(old);
		this.index.add(region);
		return old;
	}

	private static boolean sameBounds(Region a, Region b) {
		return a.type() == b.type() && a.minX() == b.minX() && a.minY() == b.minY() && a.minZ() == b.minZ()
				&& a.maxX() == b.maxX() && a.maxY() == b.maxY() && a.maxZ() == b.maxZ();
	}

	/** Uses the answers from before the region itself was looked up. */
	private void startShape(Region region) {
		PolygonShape shape = new PolygonShape();
		for (List<Sample> samples : this.cells.values()) {
			for (Sample sample : samples) {
				if (!region.boundsContain(sample.x, sample.y, sample.z)) continue;
				boolean inside = sample.ids.contains(region.id());
				if (inside || sample.isComplete()) shape.learn(sample.x, sample.z, inside);
			}
		}
		this.shapes.put(region.id(), shape);
	}

	/** The name of the most important region at a place, or null. */
	public String name(int x, int y, int z) {
		return this.known(x, y, z).stream().map(this.regions::get).filter(Objects::nonNull).filter(Region::hasName).min(Region.IMPORTANT_FIRST).map(Region::id).orElse(null);
	}

	public void remove(String id) {
		this.shapes.remove(id);
		this.updated.remove(id);
		this.doubts.remove(id);
		Region old = this.regions.remove(id);
		if (old == null) return;
		this.index.remove(old);
		this.changed(old);
	}

	/** The region does not exist anymore, so answers that name it are worthless. */
	public void removeEverywhere(String id) {
		this.remove(id);
		this.named.remove(id);
		this.cells.values().forEach(samples -> samples.removeIf(sample -> sample.ids.contains(id)));
		this.changedEverywhere();
	}

	/** A region that is only known by name so far, or null. The player may have left it already. */
	public String nextNamed() {
		for (String id : this.doubts.keySet()) {
			Region region = this.regions.get(id);
			if (region != null && region.type() != Region.Type.POLYGON && !this.unavailable.contains(id)) return id;
		}
		return this.named.isEmpty() ? null : this.named.iterator().next();
	}

	/** Whether another region needs this one, so it would be looked up again and again. */
	public boolean isNeeded(String id) {
		return id.equals(Region.GLOBAL_ID) || this.regions.values().stream().anyMatch(region -> region.parents().contains(id));
	}

	/** Remembers that the server does not show this region to us. */
	public void markUnavailable(String id) {
		this.named.remove(id);
		if (this.unavailable.add(id)) this.changedEverywhere();
	}

	/** The first region that has to be looked up to judge the given ones, or null. */
	public String missing(Collection<String> ids, long now, long maxAge) {
		for (String id : ids) {
			if (this.needsLookup(id, now, maxAge)) return id;
			Region region = this.regions.get(id);
			if (region == null) continue;
			for (String parent : region.parents()) {
				if (this.needsLookup(parent, now, maxAge)) return parent;
			}
		}
		// Hardly matters inside of regions, and outside the server tells about it anyway
		return this.needsLookup(Region.GLOBAL_ID, now, ids.isEmpty() ? maxAge : ONLY_REQUESTED) ? Region.GLOBAL_ID : null;
	}

	boolean needsLookup(String id, long now, long maxAge) {
		if (this.unavailable.contains(id)) return false;
		Checked checked = this.updated.get(id);
		return checked == null || checked.isStale(now, maxAge);
	}

	/** Whether every one of these regions was looked up, or cannot be. */
	public boolean knows(Collection<String> ids) {
		for (String id : ids) {
			if (!this.regions.containsKey(id) && !this.unavailable.contains(id)) return false;
		}
		return true;
	}

	/** Judges by the regions known so far. @return UNKNOWN if that is none of them */
	public Rights rights(Collection<String> ids, PlayerIdentity player, Right right) {
		if (this.bypass) return Rights.ALLOWED;
		List<Region> here = new ArrayList<>();
		for (String id : ids) {
			Region region = this.regions.get(id);
			if (region != null) here.add(region);
		}
		if (here.isEmpty() && !this.knows(ids)) return Rights.UNKNOWN;
		if (here.isEmpty() && !this.regions.containsKey(Region.GLOBAL_ID)) return Rights.UNKNOWN;
		return Rights.of(new RightsCalculator(this.regions, here, player).has(right));
	}

	/**
	 * Whether another player surely has no rights here. Whoever could be one of the owners or members after all does not count.
	 *
	 * @param named whether the owners and members are told by name, except for those in groups
	 */
	boolean denies(Collection<String> ids, PlayerIdentity other, Right right, boolean named) {
		List<Region> here = new ArrayList<>();
		for (String id : ids) {
			Region region = this.regions.get(id);
			if (region == null || !this.regions.keySet().containsAll(region.parents())) return false;
			here.add(region);
		}
		return !new RightsCalculator(this.regions, here, other).has(right)
				&& !new RightsCalculator(this.regions, here, named ? domain -> domain.mayContain(other) : domain -> !domain.isEmpty()).has(right);
	}

	/** @param shape the known outline of a polygon, otherwise null */
	public record StoredRegion(Region region, int[] shape) { }

	/** Everything worth keeping on disk. */
	public List<StoredRegion> store() {
		List<StoredRegion> all = new ArrayList<>();
		for (Region region : this.regions.values()) {
			PolygonShape shape = this.shapes.get(region.id());
			all.add(new StoredRegion(region, shape == null ? null : shape.toArray()));
		}
		return all;
	}

	/** Takes over everything learned in another map of the same world. */
	public void absorb(RegionMap other) {
		other.regions.values().forEach(this::store);
		this.updated.putAll(other.updated);
		this.unavailable.addAll(other.unavailable);
		this.shapes.putAll(other.shapes);
		this.cells.putAll(other.cells);
		this.named.addAll(other.named);
		this.named.removeIf(id -> this.knows(List.of(id)));
		this.changedEverywhere();
	}

	/** Fills the map from disk. The regions count as outdated, so each is checked once when entered. */
	public void restore(Collection<StoredRegion> stored) {
		for (StoredRegion entry : stored) {
			Region region = entry.region();
			if (entry.shape() != null) this.shapes.put(region.id(), new PolygonShape(entry.shape()));
			this.store(region);
			this.updated.put(region.id(), Checked.OUTDATED);
		}
		this.changedEverywhere();
	}

	/** One answer of the server, for the disk. @param size of the cell it stands for */
	public record Answer(int size, int x, int y, int z, Set<String> ids, int hidden, boolean refused, Checked checked) { }

	/**
	 * What does not have to be asked again after joining the next time.
	 *
	 * @param complete see the field of the map
	 */
	public record Answers(List<Answer> places, Map<String, Checked> regions, Set<String> unavailable, Checked complete) {
		public boolean isEmpty() {
			return this.places.isEmpty() && this.regions.isEmpty();
		}
	}

	/** @param offset what to add to the time to get one that still means something after a restart */
	public Answers answers(long now, long offset) {
		List<Answer> places = new ArrayList<>();
		this.cells.forEach((cell, samples) -> {
			for (Sample sample : samples) {
				if (now - sample.checked.time > KEEP) continue;
				places.add(new Answer(cell.size, sample.x, sample.y, sample.z, sample.ids, sample.hidden, sample.refused, sample.checked.moved(offset)));
			}
		});
		Map<String, Checked> regions = new HashMap<>();
		this.updated.forEach((id, checked) -> {
			if (now - checked.time <= KEEP) regions.put(id, checked.moved(offset));
		});
		return new Answers(places, regions, Set.copyOf(this.unavailable), this.complete == null ? null : this.complete.moved(offset));
	}

	/** Only after {@link #restore}, and only if it is certain that they are about this world. */
	public void restoreAnswers(Answers answers, long now, long offset) {
		for (Answer answer : answers.places) {
			// A clock that was changed must not make answers last forever
			if (answer.checked.time - offset > now || now - (answer.checked.time - offset) > KEEP) continue;
			Cell cell = new Cell(answer.size, Math.floorDiv(answer.x, answer.size), Math.floorDiv(answer.y, answer.size * 2), Math.floorDiv(answer.z, answer.size));
			this.cells.computeIfAbsent(cell, key -> new ArrayList<>(1)).add(new Sample(answer.x, answer.y, answer.z, answer.ids, answer.hidden, answer.refused,
					answer.checked.moved(-offset)));
		}
		answers.regions.forEach((id, checked) -> {
			if (this.regions.containsKey(id) && checked.time - offset <= now) this.updated.put(id, checked.moved(-offset));
		});
		this.unavailable.addAll(answers.unavailable);
		if (answers.complete != null && answers.complete.time - offset <= now) this.complete = answers.complete.moved(-offset);
		this.changedEverywhere();
	}

	public Collection<Region> regions() {
		return List.copyOf(this.regions.values());
	}

	/** Only the regions and their outlines, without what the server said about single spots. */
	Supplier<RegionMap> copyBorders() {
		RegionMap copy = new RegionMap();
		Collection<Region> now = this.regions();
		for (Region region : now) {
			if (region.type() == Region.Type.POLYGON) copy.shapes.put(region.id(), this.shape(region.id()).copy());
		}
		copy.bypass = this.bypass;
		return () -> {
			now.forEach(copy::store);
			return copy;
		};
	}

	/** Every region that touches the square at any height, except for the global one. */
	void regionsInColumns(int x, int z, int size, Collection<Region> target) {
		this.index.touching(x, z, size, target);
	}

	Region region(String id) {
		return this.regions.get(id);
	}

	boolean bypass() {
		return this.bypass;
	}

	/** Every region that touches the cube, except for the global one. */
	void regionsAround(int x, int y, int z, int size, Collection<Region> target) {
		this.index.touching(x, y, z, size, target);
	}

	/** Lists the blocks of a cube where the server refused to tell something. */
	void secretPlaces(int[] origin, int size, int step, RightsGrid.SecretPlaces target) {
		if (this.cells.isEmpty()) return;
		this.secretPlaces(origin, size, step, step, target);
		if (step > POLYGON_STEP) this.secretPlaces(origin, size, step, POLYGON_STEP, target);
	}

	/** @param cellSize the size of the cells to look at, one of the two that cell() uses for this step */
	private void secretPlaces(int[] origin, int size, int step, int cellSize, RightsGrid.SecretPlaces target) {
		Cell first = cell(origin[0], origin[1], origin[2], cellSize, false);
		Cell last = cell(origin[0] + size - 1, origin[1] + size, origin[2] + size - 1, cellSize, false);
		for (int cellX = first.x; cellX <= last.x; cellX++) {
			for (int cellY = first.y; cellY <= last.y; cellY++) {
				for (int cellZ = first.z; cellZ <= last.z; cellZ++) {
					Cell cell = new Cell(cellSize, cellX, cellY, cellZ);
					List<Sample> samples = this.cells.get(cell);
					if (samples != null && samples.stream().anyMatch(Sample::secret)) this.secretPlaces(origin, size, step, cell, samples, target);
				}
			}
		}
	}

	private void secretPlaces(int[] origin, int size, int step, Cell cell, List<Sample> samples, RightsGrid.SecretPlaces target) {
		int cellX = cell.x * cell.size;
		int cellY = cell.y * cell.size * 2;
		int cellZ = cell.z * cell.size;
		for (int x = Math.max(cellX, origin[0]); x < Math.min(cellX + cell.size, origin[0] + size); x++) {
			// Also the block below, players are asked for where their feet are and not for the ground
			for (int y = Math.max(cellY - 1, origin[1]); y < Math.min(cellY + cell.size * 2, origin[1] + size); y++) {
				for (int z = Math.max(cellZ, origin[2]); z < Math.min(cellZ + cell.size, origin[2] + size); z++) {
					int asked = Math.max(y, cellY);
					Set<String> cuboids = new LinkedHashSet<>();
					if (!cell.equals(cell(x, asked, z, step, this.collect(x, asked, z, cuboids)))) continue;
					Sample sample = this.find(samples, cuboids);
					if (sample == null || !sample.secret() || y < asked && !this.reachesDown(sample, x, y, z, step)) continue;
					target.add(x, y, z);
				}
			}
		}
	}

	/** Whether the block below an answer has the same regions and no answer of its own. */
	private boolean reachesDown(Sample sample, int x, int y, int z, int step) {
		Set<String> cuboids = new LinkedHashSet<>();
		boolean nearPolygon = this.collect(x, y, z, cuboids);
		return this.fits(sample, cuboids) && this.find(this.cells.get(cell(x, y, z, step, nearPolygon)), cuboids) == null;
	}

	/** The answer that holds for a spot covered by these cuboids, or null. */
	private Sample find(List<Sample> samples, Set<String> cuboids) {
		if (samples == null) return null;
		for (Sample sample : samples) if (this.fits(sample, cuboids)) return sample;
		return null;
	}

	/** The global region, parents and what an unclear answer names also count outside of their own borders. */
	private void changed(Region region) {
		if (this.isNeeded(region.id()) || this.isInSecret(region.id())) {
			this.changedEverywhere();
		} else {
			this.changedInside(region);
		}
	}

	private boolean isInSecret(String id) {
		for (List<Sample> samples : this.cells.values()) {
			for (Sample sample : samples) if (sample.secret() && sample.ids.contains(id)) return true;
		}
		return false;
	}

	/** Also covers the block below, see {@link #secretPlaces}. */
	private void changedInside(Region region) {
		this.changedInside(region.minX(), region.minY() - 1, region.minZ(), region.maxX(), region.maxY(), region.maxZ());
	}

	/** Also covers the block below, see {@link #secretPlaces}. */
	private void changedCell(int x, int y, int z, int step) {
		this.changedInside(x - step, y - step * 2 - 1, z - step, x + step, y + step * 2, z + step);
	}

	private void changedInside(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
		this.version++;
		this.areaVersion++;
		this.changes.addLast(new Change(this.areaVersion, minX, minY, minZ, maxX, maxY, maxZ));
		if (this.changes.size() > MAX_CHANGES) this.changesSince = this.changes.removeFirst().version;
	}

	private void changedEverywhere() {
		this.version++;
		this.areaVersion++;
		this.changes.clear();
		this.changesSince = this.areaVersion;
	}

	/** Whether anything may have changed inside of a cube. @param version what {@link #areaVersion} was at that time */
	public boolean changedSince(int version, int x, int y, int z, int size) {
		if (version < this.changesSince) return true;
		var latest = this.changes.descendingIterator();
		while (latest.hasNext()) {
			Change change = latest.next();
			if (change.version <= version) return false;
			if (change.touches(x, y, z, size)) return true;
		}
		return false;
	}

	/** Changes whenever the known areas may have changed, but not for every single answer. */
	public int areaVersion() {
		return this.areaVersion;
	}

	/** Changes whenever the answer for some spot may have changed. */
	public int version() {
		return this.version;
	}

	/** @return whether the spot is inside the bounding box of a polygon */
	private boolean collect(int x, int y, int z, Set<String> cuboids) {
		return collect(this.index.at(x, y, z), cuboids);
	}

	private static boolean collect(List<Region> close, Set<String> cuboids) {
		boolean nearPolygon = false;
		for (Region region : close) {
			if (region.type() == Region.Type.POLYGON) {
				nearPolygon = true;
			} else {
				cuboids.add(region.id());
			}
		}
		return nearPolygon;
	}

	private static Cell cell(int x, int y, int z, int step, boolean polygon) {
		int size = polygon ? Math.min(step, POLYGON_STEP) : step;
		// Twice as tall as wide: jumping and stairs should not cause questions
		return new Cell(size, Math.floorDiv(x, size), Math.floorDiv(y, size * 2), Math.floorDiv(z, size));
	}
}
