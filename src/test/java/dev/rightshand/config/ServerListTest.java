package dev.rightshand.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rightshand.config.ServerList.Mode;
import org.junit.jupiter.api.Test;

class ServerListTest {
	@Test
	void findsServers() {
		String list = "play.example.com, *.test.net, 10.0.0.*, other.org:25570, [::1]:7000";
		assertTrue(ServerList.contains(list, "play.example.com"));
		assertTrue(ServerList.contains(list, "PLAY.Example.com.:25565"));
		assertTrue(ServerList.contains(list, "play.example.com:1234"));
		assertFalse(ServerList.contains(list, "example.com"));
		assertFalse(ServerList.contains(list, "playXexample.com"));
		assertTrue(ServerList.contains(list, "a.b.test.net"));
		assertTrue(ServerList.contains(list, "test.net"));
		assertFalse(ServerList.contains(list, "mytest.net"));
		assertTrue(ServerList.contains(list, "10.0.0.17:25565"));
		assertTrue(ServerList.contains(list, "other.org:25570"));
		assertFalse(ServerList.contains(list, "other.org"));
		assertTrue(ServerList.contains(list, "[::1]:7000"));
		assertFalse(ServerList.contains(list, "[::1]"));
		assertTrue(ServerList.contains("::1", "::1"));
		assertFalse(ServerList.contains("", "play.example.com"));
		assertFalse(ServerList.contains(" , ,", ""));
		assertFalse(ServerList.contains("(broken[, :, :5", "play.example.com"));
	}

	@Test
	void modes() {
		assertTrue(ServerList.allows(Mode.ALL, "a.com", "b.com"));
		assertTrue(ServerList.allows(Mode.ONLY, "a.com", "a.com"));
		assertFalse(ServerList.allows(Mode.ONLY, "a.com", "b.com"));
		assertFalse(ServerList.allows(Mode.ONLY, "", "b.com"));
		assertFalse(ServerList.allows(Mode.EXCEPT, "a.com", "a.com"));
		assertTrue(ServerList.allows(Mode.EXCEPT, "a.com", "b.com"));
	}

	@Test
	void addsAndRemoves() {
		String list = ServerList.add("", "Play.example.com:25565");
		list = ServerList.add(list, "b.com:1");
		assertEquals("play.example.com:25565, b.com:1", list);
		assertTrue(ServerList.names(list, "play.example.com"));
		assertFalse(ServerList.names("*.example.com", "play.example.com"));
		assertEquals("b.com:1", ServerList.remove(list, "play.example.com"));
		assertEquals("play.example.com:25565, b.com:1", ServerList.remove(list, "b.com"));
	}

	@Test
	void keepsTheOpacityFromOlderVersions() {
		ModConfig old = ModConfig.parse("{\"overlayTint\": 40, \"overlayLine\": 60}");
		assertEquals(40, old.ownTint);
		assertEquals(60, old.ownLine);
		ModConfig now = ModConfig.parse("{\"overlayTint\": 40, \"ownTint\": 10, \"serverMode\": \"nonsense\"}");
		assertEquals(10, now.ownTint);
		assertEquals(100, now.ownLine);
		assertEquals(Mode.ALL, now.serverMode);
		assertEquals(25, ModConfig.parse("").overlayTint);
	}
}
