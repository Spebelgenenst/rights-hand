package dev.rightshand.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.rightshand.region.RegionColor;
import org.junit.jupiter.api.Test;

class CornerTest {
	@Test
	void everythingFitsAndComesBack() {
		for (float x : new float[] {-1, -0.05F, 0, 1 / 16F, 8 / 9F - 0.3F, 7.5F, 15.9375F, 16, 16.05F, 17}) {
			for (AreaMesh.Layer layer : AreaMesh.Layer.values()) {
				for (int kind = 1; kind <= 3; kind++) {
					int color = kind == 3 ? 0 : RegionColor.COUNT + 1 - kind;
					long corner = Corner.position(x, 16 - x, x / 2) | Corner.code(Corner.code(kind, layer, color)) | Corner.section(-1, -4, 300);
					assertEquals(x, Corner.x(corner), 1 / 128F);
					assertEquals(16 - x, Corner.y(corner), 1 / 128F);
					assertEquals(x / 2, Corner.z(corner), 1 / 128F);
					assertEquals(kind, Corner.kind(corner));
					assertEquals(layer.ordinal(), Corner.layer(corner));
					assertEquals(color, Corner.color(corner));
					assertEquals(0x7F, (corner >>> 43 & 63) << 1 | corner >>> 31 & 1);
					assertEquals(0xFC, corner >>> 49 & 255);
					assertEquals(300 & 127, corner >>> 57);
				}
			}
		}
	}

	/** Pixels have to be exact, or the tint would flicker inside of the blocks. */
	@Test
	void pixelsAreExact() {
		for (int pixel = -16; pixel <= 17 * 16; pixel++) assertEquals(pixel / 16F, Corner.x(Corner.position(pixel / 16F, 0, 0)));
	}
}
