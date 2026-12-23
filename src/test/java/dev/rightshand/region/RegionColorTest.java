package dev.rightshand.region;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class RegionColorTest {
	@Test
	void neighborsWithNumbersLookDifferent() {
		for (String name : new String[] {"plot", "shop-", "gs_"}) {
			for (int i = 0; i < 300; i++) assertNotEquals(RegionColor.of(name + i), RegionColor.of(name + (i + 1)), name + i);
		}
	}

	@Test
	void everyColorIsUsed() {
		Set<Integer> used = new HashSet<>();
		for (int i = 0; i < 500; i++) used.add(RegionColor.of("region" + i * 7919));
		assertEquals(RegionColor.COUNT, used.size());
	}

	@Test
	void closestColor() {
		for (int color = 1; color <= RegionColor.COUNT; color++) assertEquals(RegionColor.rgb(color), RegionColor.rgb(RegionColor.closest(RegionColor.rgb(color))));
		assertEquals(0xFF0000, RegionColor.rgb(RegionColor.closest(0xF01010)));
		// Pure green is the default for own regions
		assertEquals(0x00AA00, RegionColor.rgb(RegionColor.closest(0x00A000)));
	}

	/** The graphics card has its own copy of the list. */
	@Test
	void sameColorsInTheShader() throws IOException {
		String shader;
		try (var input = RegionColor.class.getResourceAsStream("/assets/rightshand/shaders/core/tint.vsh")) {
			shader = new String(input.readAllBytes(), StandardCharsets.UTF_8);
		}
		Matcher list = Pattern.compile("COLORS\\[(\\d+)] = int\\[\\d+]\\(([^)]*)\\)").matcher(shader);
		assertEquals(true, list.find());
		assertEquals(RegionColor.COUNT, Integer.parseInt(list.group(1)));
		List<Integer> colors = new ArrayList<>();
		for (String color : list.group(2).split(",")) colors.add(Integer.decode(color.trim()));
		for (int color = 1; color <= RegionColor.COUNT; color++) assertEquals(RegionColor.rgb(color), colors.get(color - 1));
	}
}
