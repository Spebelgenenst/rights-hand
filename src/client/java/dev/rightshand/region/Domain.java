package dev.rightshand.region;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** The owners or members of a region: lower case player names, UUIDs and permission groups. */
public record Domain(Set<String> players, Set<String> groups) {
	public static final Domain EMPTY = new Domain(Set.of(), Set.of());

	private static final Pattern BUTTONS = Pattern.compile("\\s*\\[(?:Add|Rem|Clr)]");

	/** Parses for example {@code Steve, Alex*, uuid:1234; g:builders, g:vip [Add] [Rem] [Clr]}. */
	public static Domain parse(String text) {
		String list = BUTTONS.matcher(text).replaceAll("").trim();
		if (list.isEmpty() || list.equals("(none)")) return EMPTY;

		Set<String> players = new HashSet<>();
		Set<String> groups = new HashSet<>();
		for (String part : list.split("[,;]")) {
			String entry = part.trim().toLowerCase(Locale.ROOT);
			if (entry.isEmpty() || entry.contains(" unknown uuid")) continue;
			if (entry.startsWith("g:")) {
				groups.add(entry.substring(2));
			} else {
				if (entry.startsWith("name:") || entry.startsWith("uuid:")) entry = entry.substring(5);
				if (entry.endsWith("*")) entry = entry.substring(0, entry.length() - 1);
				players.add(entry);
			}
		}
		return new Domain(players, groups);
	}

	public boolean contains(PlayerIdentity player) {
		if (this.players.contains(player.name()) || this.players.contains(player.uuid())) return true;
		for (String group : player.groups()) {
			if (this.groups.contains(group)) return true;
		}
		return false;
	}

	public boolean isEmpty() {
		return this.players.isEmpty() && this.groups.isEmpty();
	}
}
