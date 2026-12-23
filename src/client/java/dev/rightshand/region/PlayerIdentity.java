package dev.rightshand.region;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Everything a region's owner or member list can match on, in lower case. */
public record PlayerIdentity(String name, String uuid, Set<String> groups) {
	public static PlayerIdentity of(String name, String uuid, Iterable<String> groups) {
		Set<String> lower = new HashSet<>();
		for (String group : groups) lower.add(group.trim().toLowerCase(Locale.ROOT));
		return new PlayerIdentity(name.toLowerCase(Locale.ROOT), uuid.toLowerCase(Locale.ROOT), Set.copyOf(lower));
	}
}
