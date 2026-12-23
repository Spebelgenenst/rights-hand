package dev.rightshand.region;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Understands the replies of WorldGuard's {@code /rg info}. Feed it line by line, because some servers
 * split the region box into one chat message per line.
 */
public final class InfoParser {
	/** One understood line. {@link Ignored} means "belongs to a reply, but carries nothing". */
	public sealed interface Event { }
	public record Ignored() implements Event { }
	/** The complete box of a region. */
	public record Info(Region region) implements Event { }
	/** The player stands in several regions; {@code hidden} more may not be looked up. */
	public record Several(List<String> ids, int hidden) implements Event { }
	/** Last line of the "several regions" reply. */
	public record SeveralEnd() implements Event { }
	public record NoRegions() implements Event { }
	public record Refused() implements Event { }
	public record NotFound() implements Event { }
	public record UnknownCommand() implements Event { }

	private static final Ignored IGNORED = new Ignored();

	private static final Pattern HEADER = Pattern.compile("^[^\\p{L}\\p{N}]*Region Info[^\\p{L}\\p{N}]*$");
	private static final Pattern REGION = Pattern.compile("^\\s*Region: (\\S+) \\(type=(\\w+), priority=(-?\\d+)\\)\\s*$");
	private static final Pattern FLAG = Pattern.compile(
			"(?:^|, )(passthrough|build|block-break|block-place|interact|use)(?: -g (\\w+))?: (ALLOW|DENY)(?=,|\\s|$)", Pattern.CASE_INSENSITIVE);
	private static final Pattern PARENT = Pattern.compile("^[\\s\\u2937]*(\\S+) \\(parent, priority=-?\\d+\\)\\s*$");
	private static final Pattern BOUNDS = Pattern.compile(
			"^\\s*Bounds:\\s*\\((-?\\d+), ?(-?\\d+), ?(-?\\d+)\\) -> \\((-?\\d+), ?(-?\\d+), ?(-?\\d+)\\)");
	private static final Pattern HIDDEN = Pattern.compile("^(?:and )?(\\d+) hidden regions$");

	/** Texts that only occur in these replies. */
	private static final List<String> PHRASES = List.of("Current regions: ", "You're not standing in any regions.",
			"You're standing in several regions", "No region could be found with the name of");
	/** FastAsyncWorldEdit puts its name in front of most replies, and servers can choose the text. */
	private static final int MAX_PREFIX = 40;
	private static final Pattern PREFIX = Pattern.compile("^[^\\p{L}\\p{N}\\[(]*[\\[(][^\\])]{1,30}[\\])][^\\p{L}\\p{N}]*");
	private static final Pattern COLOR_CODE = Pattern.compile("\u00a7.");

	private Draft draft;

	public void reset() {
		this.draft = null;
	}

	/** @return what the line means, or {@code null} if it is not part of a {@code /rg info} reply */
	public Event accept(String fullLine) {
		if (fullLine.contains("(Please wait... fetching region information")) return IGNORED;
		String line = withoutPrefix(fullLine);
		Matcher region = REGION.matcher(line);
		if (region.matches()) {
			this.draft = new Draft(region.group(1), type(region.group(2)), Integer.parseInt(region.group(3)));
			return IGNORED;
		}

		if (this.draft != null) {
			Event event = this.acceptInsideBox(line);
			if (event != null) return event;
		}

		String text = line.trim();
		if (HEADER.matcher(text).matches()) return IGNORED;
		if (text.startsWith("You're not standing in any regions.")) return new NoRegions();
		if (text.startsWith("Current regions: ")) return several(text.substring("Current regions: ".length()));
		if (text.startsWith("You're standing in several regions")) return new SeveralEnd();
		if (text.startsWith("No region could be found with the name of")) return new NotFound();
		if (text.startsWith("You don't have permission")
				|| text.startsWith("I'm sorry, but you do not have permission to perform this command")) return new Refused();
		if (text.startsWith("Unknown command") || text.startsWith("Unknown or incomplete command")) return new UnknownCommand();
		return null;
	}

	private static String withoutPrefix(String fullLine) {
		String line = COLOR_CODE.matcher(fullLine).replaceAll("");
		for (String phrase : PHRASES) {
			int start = line.indexOf(phrase);
			if (start > 0 && start <= MAX_PREFIX) return line.substring(start);
		}
		return PREFIX.matcher(line).replaceFirst("");
	}

	private Event acceptInsideBox(String line) {
		String text = line.stripLeading();
		if (text.startsWith("Flags: ")) {
			Matcher flag = FLAG.matcher(text.substring("Flags: ".length()));
			while (flag.find()) {
				Region.Group group = flag.group(2) == null ? Region.Group.ALL : Region.Group.parse(flag.group(2));
				this.draft.flags.put(flag.group(1).toLowerCase(Locale.ROOT),
						new Region.StateFlag(flag.group(3).equalsIgnoreCase("ALLOW"), group));
			}
			return IGNORED;
		}
		if (text.startsWith("Owners: ")) {
			this.draft.owners = Domain.parse(text.substring("Owners: ".length()));
			return IGNORED;
		}
		if (text.startsWith("Members: ")) {
			this.draft.members = Domain.parse(text.substring("Members: ".length()));
			return IGNORED;
		}
		Matcher bounds = BOUNDS.matcher(line);
		if (bounds.find()) {
			Region region = this.draft.finish(bounds);
			this.draft = null;
			return new Info(region);
		}
		Matcher parent = PARENT.matcher(line);
		if (parent.matches()) {
			this.draft.parents.add(parent.group(1));
			return IGNORED;
		}
		// The region itself at the end of the parent tree, or a flag value with line breaks
		return this.draft.owners == null ? IGNORED : null;
	}

	private static Several several(String list) {
		List<String> ids = new ArrayList<>();
		int hidden = 0;
		for (String part : list.split(", ")) {
			Matcher matcher = HIDDEN.matcher(part.trim());
			if (matcher.matches()) {
				hidden = Integer.parseInt(matcher.group(1));
			} else if (!part.isBlank()) {
				ids.add(part.trim());
			}
		}
		return new Several(List.copyOf(ids), hidden);
	}

	private static Region.Type type(String name) {
		return switch (name) {
			case "global" -> Region.Type.GLOBAL;
			case "poly2d" -> Region.Type.POLYGON;
			default -> Region.Type.CUBOID;
		};
	}

	private static final class Draft {
		private final String id;
		private final Region.Type type;
		private final int priority;
		private final Map<String, Region.StateFlag> flags = new HashMap<>();
		private final List<String> parents = new ArrayList<>();
		private Domain owners;
		private Domain members;

		private Draft(String id, Region.Type type, int priority) {
			this.id = id;
			this.type = type;
			this.priority = priority;
		}

		private Region finish(Matcher b) {
			// The tree is printed from the root down
			Collections.reverse(this.parents);
			return new Region(this.id, this.type, this.priority, List.copyOf(this.parents), Map.copyOf(this.flags),
					this.owners == null ? Domain.EMPTY : this.owners, this.members == null ? Domain.EMPTY : this.members,
					Integer.parseInt(b.group(1)), Integer.parseInt(b.group(2)), Integer.parseInt(b.group(3)),
					Integer.parseInt(b.group(4)), Integer.parseInt(b.group(5)), Integer.parseInt(b.group(6)));
		}
	}
}
