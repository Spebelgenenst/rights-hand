package dev.rightshand.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** The list of servers in the settings: addresses separated by commas, with * for any text. */
public final class ServerList {
	/** What the list is good for. */
	public enum Mode { ALL, ONLY, EXCEPT }

	/** @param port empty if it is the normal one */
	private record Address(String host, String port) {
		private static Address of(String text) {
			String address = text.trim().toLowerCase(Locale.ROOT);
			// IPv6 addresses contain colons themselves, with a port they are in brackets
			int colon = address.lastIndexOf(':');
			boolean hasPort = colon >= 0 && (address.indexOf(':') == colon || address.charAt(colon - 1) == ']');
			String host = hasPort ? address.substring(0, colon) : address;
			String port = hasPort ? address.substring(colon + 1) : "";
			if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
			return new Address(host, port.equals("25565") ? "" : port);
		}

		private boolean covers(Address server) {
			if (!this.port.isEmpty() && !this.port.equals(server.port)) return false;
			if (this.host.startsWith("*.") && server.host.equals(this.host.substring(2))) return true;
			String pattern = Arrays.stream(this.host.split("\\*", -1)).map(Pattern::quote).reduce((a, b) -> a + ".*" + b).orElse("");
			return server.host.matches(pattern);
		}
	}

	private ServerList() { }

	private static List<String> entries(String list) {
		return new ArrayList<>(Arrays.stream(list.split("[,;\\s]+")).filter(entry -> !entry.isEmpty()).toList());
	}

	/** Whether the mod may work on this server. */
	public static boolean allows(Mode mode, String list, String server) {
		return mode == Mode.ALL || contains(list, server) == (mode == Mode.ONLY);
	}

	/** Whether an entry covers the server. An entry without a port covers all of them, "*.example.com" also "example.com". */
	public static boolean contains(String list, String server) {
		Address address = Address.of(server);
		return entries(list).stream().anyMatch(entry -> Address.of(entry).covers(address));
	}

	/** Whether the server itself is in the list, not only covered by another entry. */
	public static boolean names(String list, String server) {
		Address address = Address.of(server);
		return entries(list).stream().anyMatch(entry -> Address.of(entry).equals(address));
	}

	public static String add(String list, String server) {
		List<String> entries = entries(list);
		entries.add(server.trim().toLowerCase(Locale.ROOT));
		return String.join(", ", entries);
	}

	public static String remove(String list, String server) {
		Address address = Address.of(server);
		List<String> entries = entries(list);
		entries.removeIf(entry -> Address.of(entry).equals(address));
		return String.join(", ", entries);
	}
}
