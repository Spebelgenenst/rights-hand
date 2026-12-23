package dev.rightshand.region;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The part of WorldGuard's {@code FlagValueCalculator} that decides about building, applied to the
 * regions the server told us about. Follows WorldGuard's rules for priorities, parents, flag groups,
 * passthrough and the {@code __global__} region.
 */
public final class RightsCalculator {
	private final Map<String, Region> known;
	/** Whether the player is one of the owners or members. */
	private final Predicate<Domain> belongs;
	/** Highest priority first, children before their parents, the global region last. */
	private final List<Region> applicable;

	/** @param known every known region of the world by id, must include all parents of {@code here} */
	public RightsCalculator(Map<String, Region> known, List<Region> here, PlayerIdentity player) {
		this(known, here, (Domain domain) -> domain.contains(player));
	}

	RightsCalculator(Map<String, Region> known, List<Region> here, Predicate<Domain> belongs) {
		this.known = known;
		this.belongs = belongs;
		this.applicable = new ArrayList<>(here);
		this.applicable.sort(Comparator.comparingInt(Region::priority).reversed()
				.thenComparing(Comparator.comparingInt((Region region) -> region.parents().size()).reversed()));
		Region global = known.get(Region.GLOBAL_ID);
		if (global != null) this.applicable.add(global);
	}

	public boolean has(Right right) {
		return switch (right) {
			case BUILD -> this.test("block-break") || this.test("block-place");
			case BREAK -> this.test("block-break");
			case PLACE -> this.test("block-place");
			case INTERACT -> this.test("interact");
		};
	}

	/** Like {@code RegionQuery.testBuild}: a denied build flag alone does not override an allowed specific flag. */
	private boolean test(String flag) {
		Boolean specific = this.query(flag);
		if (specific != null) return specific;
		return Boolean.TRUE.equals(this.query("build"));
	}

	/** @return true for allow, false for deny, null if nothing decides */
	private Boolean query(String flag) {
		boolean build = flag.equals("build");
		int minimumPriority = Integer.MIN_VALUE;
		Set<String> ignoredParents = new HashSet<>();
		Boolean value = null;

		for (Region region : this.applicable) {
			int priority = priority(region);
			if (priority < minimumPriority) break;
			if (ignoredParents.contains(region.id())) continue;

			Boolean here = this.effectiveFlag(region, flag);
			if (here != null) {
				minimumPriority = priority;
				value = value == null ? here : value && here;
			}
			ignoredParents.addAll(region.parents());

			// Every region without passthrough protects itself
			if (build && priority != minimumPriority && !Boolean.TRUE.equals(this.effectiveFlag(region, "passthrough"))) {
				minimumPriority = priority;
			}
		}

		if (value != null || !build) return value;
		return this.membership();
	}

	/** @return true if a member of what protects this place or if nothing does, null if not a member */
	private Boolean membership() {
		int minimumPriority = Integer.MIN_VALUE;
		Set<String> ignored = new HashSet<>();

		for (Region region : this.applicable) {
			int priority = priority(region);
			if (priority < minimumPriority) break;
			if (Boolean.TRUE.equals(this.effectiveFlag(region, "passthrough"))) continue;
			if (ignored.contains(region.id())) continue;

			minimumPriority = priority;
			if (this.association(region) == Region.Association.NON_MEMBER) return null;
			ignored.addAll(region.parents());
		}
		return true;
	}

	private Boolean effectiveFlag(Region region, String flag) {
		if (region.isGlobal()) {
			Region.StateFlag value = region.flags().get(flag);
			if (flag.equals("passthrough")) {
				// With members or owners the global region acts like a normal one
				boolean protects = value != null ? !value.allow() : !region.owners().isEmpty() || !region.members().isEmpty();
				return protects ? null : Boolean.TRUE;
			}
			// WorldGuard ignores "build: allow" here
			if (flag.equals("build")) return value == null || value.allow() ? null : Boolean.FALSE;
		}

		// The first region up the family tree that sets the flag for our group wins
		Region current = region;
		Region.Association association = this.ownAssociation(region);
		int parent = 0;
		while (true) {
			Region.StateFlag value = current.flags().get(flag);
			if (value != null && value.group().contains(this.withParents(current, association))) return value.allow();

			current = parent < region.parents().size() ? this.known.get(region.parents().get(parent++)) : null;
			if (current == null) return null;
			association = strongest(association, this.ownAssociation(current));
		}
	}

	private Region.Association association(Region region) {
		return this.withParents(region, this.ownAssociation(region));
	}

	private Region.Association withParents(Region region, Region.Association association) {
		for (String id : region.parents()) {
			Region parent = this.known.get(id);
			if (parent != null) association = strongest(association, this.ownAssociation(parent));
		}
		return association;
	}

	private Region.Association ownAssociation(Region region) {
		if (this.belongs.test(region.owners())) return Region.Association.OWNER;
		return this.belongs.test(region.members()) ? Region.Association.MEMBER : Region.Association.NON_MEMBER;
	}

	private static Region.Association strongest(Region.Association a, Region.Association b) {
		return a.compareTo(b) <= 0 ? a : b;
	}

	private static int priority(Region region) {
		return region.isGlobal() ? Integer.MIN_VALUE : region.priority();
	}
}
