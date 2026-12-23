package dev.rightshand.region;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What {@code /rg info} tells about one region. Block bounds are inclusive.
 *
 * @param parents ids of all ancestors, direct parent first
 * @param flags   only the state flags that matter for building, keyed by flag name
 */
public record Region(String id, Type type, int priority, List<String> parents, Map<String, StateFlag> flags,
		Domain owners, Domain members, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
	public static final String GLOBAL_ID = "__global__";
	/** What the ids of regions start with if the server plugin did not tell their names. */
	static final String NAMELESS = "#";

	public enum Type { CUBOID, POLYGON, GLOBAL }

	/** The {@code -g} group a flag value applies to. */
	public enum Group {
		MEMBERS, OWNERS, NON_MEMBERS, NON_OWNERS, ALL, NONE;

		static Group parse(String text) {
			String name = text.toUpperCase(Locale.ROOT).replace("_", "");
			for (Group group : values()) {
				if (group.name().replace("_", "").equals(name)) return group;
			}
			return ALL;
		}

		boolean contains(Association association) {
			return switch (this) {
				case MEMBERS -> association != Association.NON_MEMBER;
				case OWNERS -> association == Association.OWNER;
				case NON_MEMBERS -> association == Association.NON_MEMBER;
				case NON_OWNERS -> association != Association.OWNER;
				case ALL -> true;
				case NONE -> false;
			};
		}
	}

	public enum Association { OWNER, MEMBER, NON_MEMBER }

	public record StateFlag(boolean allow, Group group) { }

	/** Of two regions that WorldGuard treats the same, the smaller one says more about a place. */
	static final Comparator<Region> IMPORTANT_FIRST = Comparator.comparingInt(Region::priority).reversed()
			.thenComparing(Comparator.comparingInt((Region region) -> region.parents().size()).reversed())
			.thenComparingDouble(Region::volume).thenComparing(Region::id);

	private double volume() {
		return (this.maxX - (double) this.minX + 1) * (this.maxY - (double) this.minY + 1) * (this.maxZ - (double) this.minZ + 1);
	}

	public boolean hasName() {
		return !this.isGlobal() && !this.id.startsWith(NAMELESS);
	}

	public boolean isGlobal() {
		return this.type == Type.GLOBAL;
	}

	/** For polygons this is only the bounding box, the exact outline is not part of the reply. */
	public boolean boundsContain(int x, int y, int z) {
		return !this.isGlobal()
				&& x >= this.minX && x <= this.maxX
				&& y >= this.minY && y <= this.maxY
				&& z >= this.minZ && z <= this.maxZ;
	}
}
