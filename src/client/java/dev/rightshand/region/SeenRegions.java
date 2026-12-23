package dev.rightshand.region;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Regions of one dimension that the server plugin once told about, for the maps. The plugin only talks about what is
 * close to the player, and old versions number the regions anew each time. Then they are named after what they look like
 * here. Each one also knows what it inherits, in case its parents change while it is out of sight.
 */
public final class SeenRegions {
	/** Then the oldest are forgotten. */
	private static final int MAX_REGIONS = 20_000;

	private final Map<String, RegionMap.ExactRegion> regions = new LinkedHashMap<>();
	private int version;

	public void restore(Collection<RegionMap.ExactRegion> stored) {
		for (RegionMap.ExactRegion region : stored) this.regions.put(region.region().id(), region);
	}

	public Collection<RegionMap.ExactRegion> all() {
		return List.copyOf(this.regions.values());
	}

	/** Changes when there is something to save. */
	public int version() {
		return this.version;
	}

	void add(Collection<RegionMap.ExactRegion> stable) {
		if (stable.isEmpty()) return;
		for (RegionMap.ExactRegion region : stable) {
			// At the end again, so the oldest stay in front
			this.regions.remove(region.region().id());
			this.regions.put(region.region().id(), region);
		}
		Iterator<String> oldest = this.regions.keySet().iterator();
		while (this.regions.size() > MAX_REGIONS) {
			oldest.next();
			oldest.remove();
			oldest = this.regions.keySet().iterator();
		}
		this.version++;
	}

	/** The plugin told about every region there is. */
	void replace(Collection<RegionMap.ExactRegion> stable) {
		this.regions.clear();
		this.version++;
		this.add(stable);
	}

	/** The plugin told everything about this square, so whatever it did not mention is gone. */
	void forgetAround(int x, int z, int radius) {
		if (this.regions.values().removeIf(region -> touches(region.region(), x, z, radius))) this.version++;
	}

	static boolean touches(Region region, int x, int z, int radius) {
		return region.isGlobal() || region.maxX() >= (long) x - radius && region.minX() <= (long) x + radius
				&& region.maxZ() >= (long) z - radius && region.minZ() <= (long) z + radius;
	}

	/** @param all the regions the plugin talks about at the moment, by the id it uses now */
	static List<RegionMap.ExactRegion> stable(Collection<RegionMap.ExactRegion> regions, Map<String, RegionMap.ExactRegion> all) {
		List<RegionMap.ExactRegion> stable = new ArrayList<>(regions.size());
		Map<String, Long> looks = new HashMap<>();
		for (RegionMap.ExactRegion exact : regions) {
			Region region = exact.region();
			List<RegionMap.ExactRegion> family = new ArrayList<>();
			family.add(exact);
			for (String id : region.parents()) if (all.containsKey(id)) family.add(all.get(id));

			List<String> names = new ArrayList<>();
			for (int i = 0; i < family.size(); i++) {
				long name = 17;
				for (RegionMap.ExactRegion member : family.subList(i, family.size())) {
					name = name * 1_000_003 + looks.computeIfAbsent(member.region().id(), id -> look(member.region(), member.corners()));
				}
				Region one = family.get(i).region();
				names.add(one.isGlobal() || one.hasName() ? one.id() : Region.NAMELESS + "~" + Long.toHexString(name));
			}

			Map<String, Region.StateFlag> flags = new HashMap<>();
			Set<String> owners = new HashSet<>();
			Set<String> members = new HashSet<>();
			for (RegionMap.ExactRegion member : family) {
				member.region().flags().forEach(flags::putIfAbsent);
				owners.addAll(member.region().owners().players());
				members.addAll(member.region().members().players());
			}
			stable.add(new RegionMap.ExactRegion(new Region(names.getFirst(), region.type(), region.priority(), names.subList(1, names.size()), flags,
					new Domain(owners, Set.of()), new Domain(members, Set.of()),
					region.minX(), region.minY(), region.minZ(), region.maxX(), region.maxY(), region.maxZ()), exact.corners()));
		}
		return stable;
	}

	/** A number for everything about a region but its id and parents. Is the same after a restart, unlike hashCode. */
	static long look(Region region, int[] shape) {
		long look = region.type().ordinal() * 31L + region.priority();
		for (int bound : new int[] {region.minX(), region.minY(), region.minZ(), region.maxX(), region.maxY(), region.maxZ()}) look = look * 1_000_003 + bound;
		for (Map.Entry<String, Region.StateFlag> flag : new TreeMap<>(region.flags()).entrySet()) {
			look = look * 1_000_003 + flag.getKey().hashCode() + (flag.getValue().allow() ? 1 : 0) + flag.getValue().group().ordinal() * 2L;
		}
		for (Set<String> names : List.of(region.owners().players(), region.owners().groups(), region.members().players(), region.members().groups())) {
			for (String name : new TreeSet<>(names)) look = look * 1_000_003 + name.hashCode();
			look = look * 1_000_003 + 7;
		}
		if (shape != null) for (int number : shape) look = look * 1_000_003 + number;
		return look;
	}
}
