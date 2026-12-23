package dev.rightshand.region;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

	/** What the server said about one spot. */
	private record Sample(int x, int y, int z, Set<String> ids, int hidden, boolean refused, long time) {
		/** Whether the server does not tell what is there. */
		private boolean secret() {
			return this.refused || this.ids.isEmpty() && this.hidden > 0;
		}

		private boolean isComplete() {
			return !this.refused && this.hidden == 0;
		}

		private Sample outdated() {
			return new Sample(this.x, this.y, this.z, this.ids, this.hidden, this.refused, LONG_AGO);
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
	private final Map<String, Long> updated = new HashMap<>();
	private final Map<Cell, List<Sample>> cells = new HashMap<>();
	private final Set<String> unavailable = new HashSet<>();
	/** Regions to look up by name: named by the server where several overlap, or changed since we stored them. */
	private final Set<String> named = new LinkedHashSet<>();
	/** The outlines of the polygons, as far as they are known. */
	private final Map<String, PolygonShape> shapes = new HashMap<>();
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
		if (sample == null) return new Spot(here, false, false, false, false);
		// Regions that are only known by name
		for (String id : sample.ids) if (!this.regions.containsKey(id)) here.add(id);
		return new Spot(here, true, now - sample.time > maxAge, sample.secret(), sample.hidden > 0);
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

	/** Stores the server's answer for a spot and drops cached regions that contradict it. */
	public void confirm(int x, int y, int z, int step, Collection<String> ids, int hidden, boolean refused, long now) {
		Set<String> cuboids = new LinkedHashSet<>();
		boolean nearPolygon = this.collect(x, y, z, cuboids);
		Set<String> here = new LinkedHashSet<>(ids);

		if (refused || hidden > 0) {
			// Not the full truth, so keep what we know
			here.addAll(cuboids);
		} else {
			// Deleted or resized since we stored it
			for (String id : List.copyOf(cuboids)) {
				if (here.contains(id)) continue;
				this.remove(id);
				cuboids.remove(id);
				this.named.add(id);
			}
		}
		nearPolygon = this.learnShapes(x, y, z, here, !refused && hidden == 0) || nearPolygon;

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
		samples.removeIf(sample -> this.fits(sample, cuboids) || !this.regions.keySet().containsAll(sample.ids));
		Sample sample = new Sample(x, y, z, here, hidden, refused, now);
		samples.add(sample);
		if (wasSecret || sample.secret()) this.changedCell(x, y, z, step);
		this.version++;
	}

	/** @return whether there are polygons at all */
	private boolean learnShapes(int x, int y, int z, Set<String> here, boolean complete) {
		boolean near = false;
		for (Region region : this.index.at(x, y, z)) {
			if (region.type() != Region.Type.POLYGON) continue;
			boolean inside = here.contains(region.id());
			near = true;
			if (!inside && !complete) continue;
			if (this.shape(region.id()).contradicts(x, z, inside)) {
				// Changed or deleted, so none of the old answers can be trusted
				this.shapes.put(region.id(), new PolygonShape());
				this.named.add(region.id());
			}
			if (this.shape(region.id()).learn(x, z, inside)) this.changedInside(region);
		}
		return near;
	}

	/** Asks the server again about this spot and its regions, but keeps the old answers until then. */
	public void expire(int x, int y, int z, int step) {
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
		ids.forEach(id -> this.updated.replace(id, LONG_AGO));
		this.unavailable.removeAll(ids);
		this.version++;
	}

	/** Checks every region and every place again when the player gets there, but keeps the old answers until then. */
	public void expireAll() {
		this.updated.replaceAll((id, time) -> LONG_AGO);
		for (List<Sample> samples : this.cells.values()) {
			samples.replaceAll(Sample::outdated);
		}
		this.unavailable.clear();
		this.version++;
	}

	/** Drops the answer for this spot, so only the known borders count until the server is asked again. */
	public void forget(int x, int y, int z, int step) {
		for (boolean polygon : new boolean[] {false, true}) {
			List<Sample> samples = this.cells.remove(cell(x, y, z, step, polygon));
			if (samples != null && samples.stream().anyMatch(Sample::secret)) this.changedCell(x, y, z, step);
		}
		this.version++;
	}

	public void put(Region region, long now) {
		Region old = this.store(region);
		this.updated.put(region.id(), now);
		this.unavailable.remove(region.id());
		this.named.remove(region.id());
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

	public void remove(String id) {
		this.shapes.remove(id);
		this.updated.remove(id);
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
		return this.needsLookup(Region.GLOBAL_ID, now, maxAge) ? Region.GLOBAL_ID : null;
	}

	private boolean needsLookup(String id, long now, long maxAge) {
		if (this.unavailable.contains(id)) return false;
		Long time = this.updated.get(id);
		return time == null || now - time > maxAge;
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
			this.updated.put(region.id(), LONG_AGO);
		}
		this.changedEverywhere();
	}

	public Collection<Region> regions() {
		return List.copyOf(this.regions.values());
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
