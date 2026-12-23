package dev.rightshand.region;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

	private final ServerRegions regions = new ServerRegions();

	private Rights at(int x, int y, int z) {
		return this.regions.rights(x, y, z, ME, Right.BUILD);
	}

	@Test
	void readsWhatThePluginWrites() throws IOException {
		assertTrue(this.regions.accept(START, ID));
		assertFalse(this.regions.covers(5, -6));
		assertFalse(this.regions.accept(UPDATE, ID));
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
	void anotherWorldOrNoPluginForgetsEverything() throws IOException {
		this.regions.accept(UPDATE, ID);
		assertFalse(this.regions.isActive());
		this.regions.accept(START, ID);
		this.regions.accept(UPDATE, ID);
		this.regions.accept(START, ID);
		assertTrue(this.regions.isActive() && this.regions.map().regions().isEmpty());
		this.regions.accept(END, ID);
		assertFalse(this.regions.isActive());
	}

	@Test
	void unfinishedUpdatesDoNotCount() throws IOException {
		this.regions.accept(START, ID);
		byte[] first = UPDATE.clone();
		first[1] = 0;
		this.regions.accept(first, ID);
		assertFalse(this.regions.covers(5, -6));
		this.regions.accept(UPDATE, ID);
		assertTrue(this.regions.covers(5, -6));
	}

	@Test
	void brokenMessagesAreRefused() throws IOException {
		this.regions.accept(START, ID);
		assertThrows(IOException.class, () -> this.regions.accept(new byte[] {9}, ID));
		for (int length = 0; length < UPDATE.length; length++) {
			byte[] cut = Arrays.copyOf(UPDATE, length);
			assertThrows(IOException.class, () -> this.regions.accept(cut, ID));
		}
	}
}
