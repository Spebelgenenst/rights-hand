package dev.rightshand;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Answers {@code rg i} with the texts of WorldGuard 7. */
final class FakeWorldGuard {
	record Box(String id, String head, String flags, String tree, String owners, String members, int[] b) {
		boolean contains(int[] p) {
			return p[0] >= b[0] && p[1] >= b[1] && p[2] >= b[2] && p[0] <= b[3] && p[1] <= b[4] && p[2] <= b[5];
		}

		String text() {
			return "--------- Region Info ---------\nRegion: " + id + " (" + head + ")\nFlags: " + flags + "\n" + tree
					+ "Owners: " + owners + "\nMembers: " + members + "\nBounds: (" + b[0] + ", " + b[1] + ", " + b[2] + ") -> ("
					+ b[3] + ", " + b[4] + ", " + b[5] + ")\n";
		}
	}

	final Map<String, Box> regions = new LinkedHashMap<>();
	final List<String> commands = new ArrayList<>();
	int[] position = {0, 64, 0};

	FakeWorldGuard() {
		this.global("(none)");
	}

	void global(String flags) {
		this.regions.put("__global__", new Box("__global__", "type=global, priority=0", flags, "", "(none)", "(none)", new int[6]));
	}

	void cuboid(String id, int priority, String flags, String owners, String members, int... bounds) {
		this.regions.put(id, new Box(id, "type=cuboid, priority=" + priority, flags, "", owners, members, bounds));
	}

	/** Put in front of everything but errors, like FastAsyncWorldEdit does. */
	String prefix = "";

	boolean mayList = true;
	/** Whether the chat shows each line on its own. */
	boolean splitLines;

	private String list(int page) {
		List<String> ids = List.copyOf(this.regions.keySet());
		StringBuilder text = new StringBuilder("------- Regions -------\n");
		for (int i = page * 8 - 8; i < Math.min(ids.size(), page * 8); i++) text.append(i + 1).append(". ").append(i % 3 == 1 ? "+ " : "").append(ids.get(i)).append(" [Info] [TP-Center]\n");
		int pages = (ids.size() + 7) / 8;
		return text + (pages == 1 ? "-----------------------" : "------- Page " + page + " of " + pages + " >>> -------");
	}

	/** @return one entry per chat message */
	List<String> run(String command) {
		this.commands.add(command);
		if (command.startsWith("rg list")) {
			if (!this.mayList) return List.of("You don't have permission.");
			String text = this.list(command.equals("rg list") ? 1 : Integer.parseInt(command.substring(8)));
			return this.splitLines ? text.lines().toList() : List.of(this.prefix + text);
		}
		if (command.startsWith("rg i ")) {
			Box box = this.regions.get(command.substring(5));
			return List.of(box == null ? "No region could be found with the name of '" + command.substring(5) + "'." : this.prefix + box.text());
		}
		List<Box> here = this.regions.values().stream().filter(b -> !b.id.equals("__global__") && b.contains(this.position)).toList();
		if (here.isEmpty()) {
			return List.of("You're not standing in any regions. Using the global region for this world instead.",
					this.prefix + this.regions.get("__global__").text());
		}
		if (here.size() > 1) {
			return List.of(this.prefix + "Current regions: " + String.join(", ", here.stream().map(Box::id).toList()),
					"You're standing in several regions (please pick one).");
		}
		return List.of(this.prefix + here.getFirst().text());
	}
}
