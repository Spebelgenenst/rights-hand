package dev.rightshand.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.rightshand.region.RightsGrid;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ModConfigTest {
	@Test
	void oneSetOfValuesWhileEachRegionHasItsOwnColor() {
		ModConfig config = ModConfig.parse("{\"overlay\": false, \"overlayOwn\": true, \"overlayTint\": 40, \"ownTint\": 10, \"ownGrid\": 5}");
		assertEquals(40, config.regionsTint, "starts with the values of other regions");
		assertEquals(0, config.tint(RightsGrid.OTHER), "switched off");
		assertEquals(10, config.tint(RightsGrid.OWN));
		assertEquals(RightsGrid.OWN, config.shownKinds());
		assertEquals(0, config.coloredKinds());

		config.overlayColors = ModConfig.Colors.REGIONS;
		config.regionsTint = 60;
		for (int kind : new int[] {RightsGrid.OTHER, RightsGrid.OWN}) {
			assertEquals(60, config.tint(kind));
			assertEquals(100, config.line(kind));
			assertEquals(0, config.grid(kind));
		}
		assertEquals(RightsGrid.OTHER | RightsGrid.OWN, config.coloredKinds());
		config.overlayRegions = false;
		assertEquals(0, config.shownKinds());
		assertFalse(config.showsGround() || config.showsGrid());

		config.overlayColors = ModConfig.Colors.RIGHTS;
		assertEquals(10, config.tint(RightsGrid.OWN), "the old values are still there");
		assertEquals(5, config.grid(RightsGrid.OWN));
	}

	@Test
	void landWithoutARegion() {
		ModConfig config = ModConfig.parse("{\"overlay\": true, \"overlayInAdventure\": true}");
		assertFalse(config.showsGlobal(), "off by default, also with older settings");
		config.overlayGlobal = true;
		assertTrue(config.showsGlobal());
		config.overlay = false;
		assertFalse(config.showsGlobal());
		config.overlay = true;
		config.overlayColors = ModConfig.Colors.REGIONS;
		assertFalse(config.showsGlobal(), "has no color of its own");
		config.overlayColors = ModConfig.Colors.RIGHTS;
		config.overlayGlobal = false;
		assertFalse(config.showsGlobal());
	}

	/** Both buttons in the settings set exactly what is in these files. */
	@Test
	void profiles() throws IOException {
		Gson gson = new Gson();
		Map<String, ModConfig> profiles = Map.of("default", new ModConfig(), "info", ModConfig.info());
		for (String name : profiles.keySet()) {
			try (InputStream file = ModConfigTest.class.getResourceAsStream("/profile_" + name + ".json")) {
				String text = new String(file.readAllBytes(), StandardCharsets.UTF_8);
				JsonObject expected = gson.fromJson(text, JsonObject.class);
				assertEquals(expected, gson.fromJson(gson.toJson(profiles.get(name)), JsonObject.class), name);
				assertEquals(expected, gson.fromJson(gson.toJson(ModConfig.parse(text)), JsonObject.class), name + " after loading");
			}
		}
	}

	@Test
	void theOverlayKeyShowsTheInfoProfile() {
		ModConfig info = ModConfig.info();
		assertEquals(0, info.shownKinds(), "off at first");
		info.overlayRegions = true;
		assertTrue(info.showsGround() && info.showsGrid());
	}
}
