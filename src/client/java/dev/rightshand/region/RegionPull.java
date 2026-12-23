package dev.rightshand.region;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fetches every region of a world: first the names from the pages of {@code /rg list}, then each region by its name. */
final class RegionPull {
	enum State { LISTING, LOOKING_UP, DONE, REFUSED, FAILED, STOPPED }

	private static final Pattern ENTRY = Pattern.compile("^\\s*\\d+\\.\\s+(?:[+-] ?(?=\\S+(?: \\[|\\s*$)))?([\\w,'\\-+/]+)(?: \\[.*)?\\s*$");
	private static final Pattern PAGE = Pattern.compile("Page (\\d+) of (\\d+)");
	private static final Pattern BORDER = Pattern.compile("^[^\\p{L}\\p{N}]+$");
	private static final Pattern TITLE = Pattern.compile("^.{0,40}?[^\\p{L}\\p{N}]*\\bRegions\\b.*$");
	private static final int MAX_TRIES = 3;

	private State state = State.LISTING;
	private int page = 1;
	private int pages = 1;
	private final Set<String> onPage = new LinkedHashSet<>();
	private final Set<String> names = new LinkedHashSet<>();
	private final Deque<String> queue = new ArrayDeque<>();
	private int total;
	private int tries;

	State state() {
		return this.state;
	}

	boolean isRunning() {
		return this.state == State.LISTING || this.state == State.LOOKING_UP;
	}

	int page() {
		return this.page;
	}

	int done() {
		return this.total - this.queue.size();
	}

	int total() {
		return this.total;
	}

	/** How many commands are still to come, as far as that is known. */
	int remaining() {
		return this.state == State.LISTING ? this.pages - this.page + 1 : this.queue.size();
	}

	Set<String> names() {
		return this.names;
	}

	void end(State state) {
		if (this.isRunning()) this.state = state;
	}

	/** The region to ask for next. */
	String next() {
		return this.queue.peek();
	}

	/** That region was answered, in whichever way. */
	void answered(String id) {
		if (!id.equalsIgnoreCase(this.queue.peek())) return;
		this.queue.remove();
		this.tries = 0;
		if (this.queue.isEmpty()) this.end(State.DONE);
	}

	/** Nothing came back in time. */
	void timedOut() {
		this.onPage.clear();
		if (++this.tries >= MAX_TRIES) this.end(State.FAILED);
	}

	/**
	 * Reads a part of a page.
	 *
	 * @return whether the message belongs to the list. The page is complete when {@link #page} or {@link #state} changed
	 */
	boolean list(List<String> lines, RegionMap map, long now, long maxAge) {
		boolean understood = false;
		boolean complete = false;
		for (String line : lines) {
			String text = line.replaceAll("\u00a7.", "");
			Matcher entry = ENTRY.matcher(text);
			Matcher number = PAGE.matcher(text);
			if (entry.matches()) {
				this.onPage.add(entry.group(1));
				understood = true;
			} else if (number.find()) {
				this.pages = Integer.parseInt(number.group(2));
				understood = complete = true;
			} else if (text.contains("No results found")) {
				understood = complete = true;
			} else if (BORDER.matcher(text).matches()) {
				understood |= !this.onPage.isEmpty();
				complete |= !this.onPage.isEmpty();
			} else if (TITLE.matcher(text).matches() || text.contains("(Please wait... fetching region list")) {
				understood = true;
			}
		}
		if (complete) this.pageComplete(map, now, maxAge);
		return understood;
	}

	private void pageComplete(RegionMap map, long now, long maxAge) {
		this.names.addAll(this.onPage);
		this.onPage.clear();
		this.tries = 0;
		if (this.page < this.pages) {
			this.page++;
			return;
		}
		// Not again what was just looked up while walking around
		for (String name : this.names) if (map.needsLookup(name, now, maxAge)) this.queue.add(name);
		this.total = this.queue.size();
		this.state = this.queue.isEmpty() ? State.DONE : State.LOOKING_UP;
	}
}
