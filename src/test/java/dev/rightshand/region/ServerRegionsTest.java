package dev.rightshand.region;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ServerRegionsTest {
	private static final String ID = "00000000-0000-0001-0000-000000000002";
	private static final PlayerIdentity ME = PlayerIdentity.of("Tester", ID, List.of());
	private static final byte[] START = {0};
	private static final byte[] END = {2};

	/** Written by the plugin, its test MessagesTest expects the same bytes. */
	private static final byte[] UPDATE = HexFormat.of().parseHex("01010000000005fffffffa000000e000000001000000070000000300000000020000000000000000000009000000000000000100000000"
			+ "000100060000000000000000fffffff6ffffffc0ffffffec0000001e0000013f0000002800000002010000000500020000000900000000"
			+ "0100000001000000000000003c000000000000000900000046000000090000000300000000000000000000000900000000000000000000"
			+ "0009");

	private static final byte[] NAMED_UPDATE = HexFormat.of().parseHex("01010000000005fffffffa000000e0000000010004676f6e6500000003000a5f5f676c6f62616c5f5f0200000000000000000000090000"
			+ "000000046369747900000000000100060000000000000000fffffff6ffffffc0ffffffec0000001e0000013f000000280004706c6f7401"
			+ "000000050002000000090000000001000463697479000000000000003c0000000000000009000000460000000900000003000000000000"
			+ "000000000009000000000000000000000009");

	private static final byte[] PEOPLE_UPDATE = HexFormat.of().parseHex("01010000000005fffffffa000000e0000000010004676f6e6500000002000a5f5f676c6f62616c5f5f02000000000000000000000000"
			+ "000000000000000000000000000004636974790000000000010000000002002430303030303030302d303030302d303030352d303030"
			+ "302d3030303030303030303030360003626f62020100000002002430303030303030302d303030302d303030312d303030302d303030"
			+ "3030303030303030320004416c6578000000000000000000000000010000000200000003000000040000000500000006");

	private final ServerRegions regions = new ServerRegions();

	private Rights at(int x, int y, int z) {
		return this.regions.rights(x, y, z, ME, Right.BUILD);
	}

	@Test
	void readsWhatThePluginWrites() throws IOException {
		assertTrue(this.regions.accept(START, ServerRegions.NUMBERS, ID, 0));
		assertFalse(this.regions.covers(5, -6));
		assertFalse(this.regions.accept(UPDATE, ServerRegions.NUMBERS, ID, 0));
		assertTrue(this.regions.covers(5 + 224, -6 - 224));
		assertFalse(this.regions.covers(5 + 225, -6));

		Domain others = new Domain(Set.of("?"), Set.of());
		assertEquals(Set.of(
				new Region("__global__", Region.Type.GLOBAL, 0, List.of(), Map.of("passthrough", new Region.StateFlag(false, Region.Group.ALL)),
						Domain.EMPTY, Domain.EMPTY, 0, 0, 0, 0, 0, 0),
				new Region("#1", Region.Type.CUBOID, 0, List.of(), Map.of("build", new Region.StateFlag(true, Region.Group.NON_MEMBERS)),
						others, Domain.EMPTY, -10, -64, -20, 30, 319, 40),
				new Region("#2", Region.Type.POLYGON, 5, List.of("#1"), Map.of("interact", new Region.StateFlag(false, Region.Group.ALL)),
						Domain.EMPTY, new Domain(Set.of(ID), Set.of()), 0, 60, 0, 9, 70, 9)), Set.copyOf(this.regions.map().regions()));

		assertEquals(Rights.DENIED, this.at(100, 65, 0));
		assertEquals(Rights.ALLOWED, this.at(20, 65, 0));
		assertEquals(Rights.ALLOWED, this.at(2, 65, 2));
		assertEquals(Rights.DENIED, this.regions.rights(2, 65, 2, ME, Right.INTERACT));
		assertEquals(Set.of("#1", "#2"), this.regions.map().known(4, 65, 5));
		assertEquals(Set.of("#1"), this.regions.map().known(5, 65, 5));
	}

	@Test
	void readsNames() throws IOException {
		this.regions.accept(START, ServerRegions.NAMES, ID, 0);
		this.regions.accept(NAMED_UPDATE, ServerRegions.NAMES, ID, 0);
		assertEquals(Set.of("__global__", "city", "plot"), Set.copyOf(this.regions.map().regions().stream().map(Region::id).toList()));
		assertEquals(List.of("city"), this.regions.map().region("plot").parents());
		assertEquals(Rights.ALLOWED, this.at(2, 65, 2));
		assertEquals("plot", this.regions.map().name(2, 65, 2));
		assertEquals("city", this.regions.map().name(20, 65, 0));
		assertNull(this.regions.map().name(100, 65, 0));
		for (int length = 0; length < NAMED_UPDATE.length; length++) {
			byte[] cut = Arrays.copyOf(NAMED_UPDATE, length);
			assertThrows(IOException.class, () -> this.regions.accept(cut, ServerRegions.NAMES, ID, 0));
		}

		// Numbers are no names
		this.regions.accept(START, ServerRegions.NUMBERS, ID, 0);
		this.regions.accept(UPDATE, ServerRegions.NUMBERS, ID, 0);
		assertNull(this.regions.map().name(2, 65, 2));
	}

	private boolean denies(String name, int id, int x) {
		return this.regions.denies(x, 3, 4, PlayerIdentity.of(name, "00000000-0000-000" + id + "-0000-000000000009", List.of()), Right.BUILD);
	}

	@Test
	void readsWhoOwnersAndMembersAre() throws IOException {
		this.regions.accept(START, ServerRegions.PEOPLE, ID, 0);
		this.regions.accept(PEOPLE_UPDATE, ServerRegions.PEOPLE, ID, 0);
		Region city = this.regions.map().region("city");
		assertEquals(new Domain(Set.of("bob", "00000000-0000-0005-0000-000000000006"), Set.of()), city.owners());
		assertEquals(new Domain(Set.of("alex", "?", ID), Set.of()), city.members());
		assertEquals(Rights.ALLOWED, this.at(2, 3, 4));
		// A group is a member, so it could be anybody
		assertFalse(this.denies("Stranger", 9, 2));
		// Nobody else is mentioned in what is kept for the maps
		for (RegionMap.ExactRegion region : this.regions.everSeen()) {
			for (Domain domain : List.of(region.region().owners(), region.region().members())) assertTrue(Set.of("?", ID).containsAll(domain.players()));
		}
		for (int length = 0; length < PEOPLE_UPDATE.length; length++) {
			byte[] cut = Arrays.copyOf(PEOPLE_UPDATE, length);
			assertThrows(IOException.class, () -> this.regions.accept(cut, ServerRegions.PEOPLE, ID, 0));
		}
	}

	@Test
	void otherPlayers() throws IOException {
		// The same without the group
		byte[] update = PEOPLE_UPDATE.clone();
		String text = new String(update, java.nio.charset.StandardCharsets.ISO_8859_1);
		int group = text.indexOf("bob") + 4;
		assertEquals(1, update[group]);
		update[group] = 0;
		this.regions.accept(START, ServerRegions.PEOPLE, ID, 0);
		this.regions.accept(update, ServerRegions.PEOPLE, ID, 0);
		assertTrue(this.denies("Stranger", 9, 2));
		assertFalse(this.denies("Bob", 9, 2) || this.denies("ALEX", 9, 2));
		assertFalse(this.regions.denies(2, 3, 4, PlayerIdentity.of("Renamed", "00000000-0000-0005-0000-000000000006", List.of()), Right.BUILD));
		assertFalse(this.denies("Stranger", 9, 100), "outside of the region");
		assertFalse(this.denies("Stranger", 9, 5000), "too far away to know");

		// That this player may build everywhere says nothing about others, unless it is because of the world
		update[2] = 1;
		this.regions.accept(update, ServerRegions.PEOPLE, ID, 0);
		assertTrue(this.regions.bypass() && this.denies("Stranger", 9, 2));
		update[2] = 2;
		this.regions.accept(update, ServerRegions.PEOPLE, ID, 0);
		assertTrue(this.regions.bypass());
		assertFalse(this.denies("Stranger", 9, 2));
	}

	/** They only tell that there are others, but not who. */
	@Test
	void otherPlayersWithOldPlugins() throws IOException {
		this.regions.accept(START, ServerRegions.NAMES, ID, 0);
		this.regions.accept(NAMED_UPDATE, ServerRegions.NAMES, ID, 0);
		PlayerIdentity stranger = PlayerIdentity.of("Stranger", "9", List.of());
		assertFalse(this.regions.denies(2, 65, 2, stranger, Right.BUILD));
		assertTrue(this.regions.denies(2, 65, 2, stranger, Right.INTERACT), "denied for everybody");
		assertTrue(this.regions.denies(100, 65, 0, stranger, Right.BUILD), "nobody may build outside of regions");
	}

	@Test
	void switchedOffByTheServer() throws IOException {
		this.regions.accept(START, ServerRegions.NAMES, ID, 0);
		this.regions.accept(NAMED_UPDATE, ServerRegions.NAMES, ID, 0);
		this.regions.accept(new byte[] {5}, ServerRegions.NAMES, ID, 0);
		assertTrue(this.regions.isOff() && !this.regions.isActive() && this.regions.map().regions().isEmpty());
		this.regions.accept(START, ServerRegions.NAMES, ID, 0);
		assertFalse(this.regions.isOff());
		this.regions.accept(new byte[] {5}, ServerRegions.NAMES, ID, 0);
		// Another server
		this.regions.reset();
		assertFalse(this.regions.isOff());
	}

	@Test
	void anotherWorldOrNoPluginForgetsEverything() throws IOException {
		this.regions.accept(UPDATE, ServerRegions.NUMBERS, ID, 0);
		assertFalse(this.regions.isActive());
		this.regions.accept(START, ServerRegions.NUMBERS, ID, 0);
		this.regions.accept(UPDATE, ServerRegions.NUMBERS, ID, 0);
		this.regions.accept(START, ServerRegions.NUMBERS, ID, 0);
		assertTrue(this.regions.isActive() && this.regions.map().regions().isEmpty());
		this.regions.accept(END, ServerRegions.NUMBERS, ID, 0);
		assertFalse(this.regions.isActive());
	}

	@Test
	void unfinishedUpdatesDoNotCount() throws IOException {
		this.regions.accept(START, ServerRegions.NUMBERS, ID, 0);
		byte[] first = UPDATE.clone();
		first[1] = 0;
		this.regions.accept(first, ServerRegions.NUMBERS, ID, 0);
		assertFalse(this.regions.covers(5, -6));
		this.regions.accept(UPDATE, ServerRegions.NUMBERS, ID, 0);
		assertTrue(this.regions.covers(5, -6));
	}

	@Test
	void brokenMessagesAreRefused() throws IOException {
		this.regions.accept(START, ServerRegions.NUMBERS, ID, 0);
		assertThrows(IOException.class, () -> this.regions.accept(new byte[] {9}, ServerRegions.NUMBERS, ID, 0));
		for (int length = 0; length < UPDATE.length; length++) {
			byte[] cut = Arrays.copyOf(UPDATE, length);
			assertThrows(IOException.class, () -> this.regions.accept(cut, ServerRegions.NUMBERS, ID, 0));
		}
	}
}
