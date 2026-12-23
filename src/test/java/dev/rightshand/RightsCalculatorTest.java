package dev.rightshand;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rightshand.region.Domain;
import dev.rightshand.region.InfoParser;
import dev.rightshand.region.PlayerIdentity;
import dev.rightshand.region.Region;
import dev.rightshand.region.Right;
import dev.rightshand.region.RightsCalculator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RightsCalculatorTest {
	private static final PlayerIdentity ME = PlayerIdentity.of("Tester", "11111111-2222-3333-4444-555555555555", List.of("VIP"));
	private final Map<String, Region> known = new HashMap<>();

	private static Region parse(String text) {
		InfoParser parser = new InfoParser();
		Region region = null;
		for (String line : text.split("\n")) {
			if (parser.accept(line) instanceof InfoParser.Info(Region parsed)) region = parsed;
		}
		return region;
	}

	private Region add(String id, int priority, String flags, String tree, String owners, String members) {
		String type = id.equals("__global__") ? "global" : "cuboid";
		Region region = parse("Region: " + id + " (type=" + type + ", priority=" + priority + ")\nFlags: " + flags + "\n" + tree
				+ "Owners: " + owners + "\nMembers: " + members + "\nBounds: (0, 0, 0) -> (9, 9, 9)");
		this.known.put(id, region);
		return region;
	}

	private boolean can(Right right, Region... here) {
		return new RightsCalculator(this.known, List.of(here), ME).has(right);
	}

	@Test
	void parsesTheWholeBox() {
		Region region = parse("""
				------------------ Region Info ------------------
				Region: shop_1 (type=poly2d, priority=-3)
				Flags: greeting: Hi, you, build -g NON_MEMBERS: DENY, use: ALLOW, tnt: DENY [Flags]
				city (parent, priority=0)
				 \u2937quarter (parent, priority=1)
				  \u2937shop_1 [X]
				Owners: Alex*, name:Steve; g:Admin, g:mods [Add] [Rem] [Clr]
				Members: 2 unknown uuids [Add]
				Bounds: (-10, -64, 5) -> (20, 319, 30) [Center Teleport]""");
		assertEquals(Region.Type.POLYGON, region.type());
		assertEquals(-3, region.priority());
		assertEquals(List.of("quarter", "city"), region.parents());
		assertEquals(Map.of("build", new Region.StateFlag(false, Region.Group.NON_MEMBERS),
				"use", new Region.StateFlag(true, Region.Group.ALL)), region.flags());
		assertEquals(java.util.Set.of("alex", "steve"), region.owners().players());
		assertEquals(java.util.Set.of("admin", "mods"), region.owners().groups());
		assertEquals(new Domain(java.util.Set.of("?"), java.util.Set.of()), region.members(), "somebody unknown");
		assertTrue(region.boundsContain(-10, 319, 30));
		assertFalse(region.boundsContain(-11, 319, 30));
	}

	@Test
	void parsesSeveralRegionsAndUnrelatedChat() {
		InfoParser parser = new InfoParser();
		InfoParser.Several several = assertInstanceOf(InfoParser.Several.class, parser.accept("Current regions: a, b, and 2 hidden regions"));
		assertEquals(List.of("a", "b"), several.ids());
		assertEquals(2, several.hidden());
		assertEquals(3, assertInstanceOf(InfoParser.Several.class, parser.accept("Current regions: 3 hidden regions")).hidden());
		assertNull(parser.accept("<Bob> Region: nice"));
		assertNull(parser.accept("Owners: nobody"));
	}

	@Test
	void membershipDecidesByDefault() {
		assertFalse(this.can(Right.BUILD, this.add("a", 0, "(none)", "", "Bob", "Alex")));
		assertTrue(this.can(Right.BUILD, this.add("b", 0, "(none)", "", "tester", "(none)")));
		assertTrue(this.can(Right.BUILD, this.add("c", 0, "(none)", "", "Bob", "TESTER*")));
		assertTrue(this.can(Right.BUILD, this.add("d", 0, "(none)", "", "Bob", "g:vip")));
	}

	@Test
	void flagsOverrideMembership() {
		assertTrue(this.can(Right.BUILD, this.add("a", 0, "build: ALLOW", "", "Bob", "(none)")));
		assertFalse(this.can(Right.BUILD, this.add("b", 0, "build: DENY", "", "Tester", "(none)")));
		assertTrue(this.can(Right.BUILD, this.add("c", 0, "build -g NON_MEMBERS: DENY", "", "Tester", "(none)")));
		assertFalse(this.can(Right.BUILD, this.add("d", 0, "build -g MEMBERS: ALLOW", "", "Bob", "(none)")));
		Region mine = this.add("e", 0, "block-break: ALLOW", "", "Bob", "(none)");
		assertTrue(this.can(Right.BREAK, mine));
		assertFalse(this.can(Right.PLACE, mine));
		assertTrue(this.can(Right.BUILD, mine));
		assertTrue(this.can(Right.INTERACT, this.add("f", 0, "interact: ALLOW", "", "Bob", "(none)")));
	}

	@Test
	void wildernessDependsOnTheGlobalFlags() {
		this.add("__global__", 0, "(none)", "", "(none)", "(none)");
		assertTrue(this.can(Right.BUILD));
		this.add("__global__", 0, "build: DENY", "", "(none)", "(none)");
		assertFalse(this.can(Right.BUILD));
		this.add("__global__", 0, "passthrough: DENY", "", "(none)", "(none)");
		assertFalse(this.can(Right.BUILD));
		this.add("__global__", 0, "passthrough: DENY", "", "(none)", "Tester");
		assertTrue(this.can(Right.BUILD));
		this.add("__global__", 0, "(none)", "", "(none)", "Bob");
		assertFalse(this.can(Right.BUILD));
		// Own land still works when the wilderness is protected
		assertTrue(this.can(Right.BUILD, this.add("mine", 0, "(none)", "", "Tester", "(none)")));
	}

	@Test
	void prioritiesAndPassthrough() {
		Region city = this.add("city", 0, "(none)", "", "Bob", "(none)");
		Region plot = this.add("plot", 5, "(none)", "", "Tester", "(none)");
		assertTrue(this.can(Right.BUILD, city, plot));
		Region same = this.add("same", 0, "(none)", "", "Tester", "(none)");
		assertFalse(this.can(Right.BUILD, city, same), "same priority needs membership in both");
		Region marker = this.add("marker", 9, "passthrough: ALLOW", "", "(none)", "(none)");
		assertTrue(this.can(Right.BUILD, marker, plot, city));
		assertTrue(this.can(Right.BUILD, marker));
	}

	@Test
	void parentsShareMembersAndFlags() {
		Region root = this.add("root", 0, "(none)", "", "Tester", "(none)");
		Region child = this.add("child", 0, "(none)", "root (parent, priority=0)\n \u2937child\n", "Bob", "(none)");
		assertTrue(this.can(Right.BUILD, child));
		assertTrue(this.can(Right.BUILD, root, child));
		this.add("root", 0, "build: DENY", "", "Tester", "(none)");
		assertFalse(this.can(Right.BUILD, child));
	}
}
