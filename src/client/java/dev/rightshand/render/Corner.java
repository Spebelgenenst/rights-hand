package dev.rightshand.render;

/**
 * One corner of a face or one end of a line, packed into 8 bytes. That is also how the graphics card gets it.
 *
 * <pre>
 * bits  0-10, 11-21, 32-42  x, y, z inside of the section, see SCALE
 * bits 22-23                the kind of area
 * bits 24-25                the layer
 * bits 26-30                the color of the region, or 0
 * bit  31 and bits 43-48    the lowest 7 bits of the section's x
 * bits 49-56, 57-63         the lowest 8 bits of its y and the lowest 7 bits of its z
 * </pre>
 */
final class Corner {
	/** Exact for everything that Minecraft builds from 16 pixels per block. */
	private static final float SCALE = 64;
	/** Shapes can reach a little out of their section. */
	private static final float OFFSET = 8;

	/** In chunks. The place of anything further away is not clear anymore. */
	static final int MAX_DISTANCE = 62;
	/** Where the kind starts, and after it the layer and the color. */
	private static final int CODE = 22;

	private Corner() { }

	/** The part that is the same everywhere in a section. */
	static long section(int x, int y, int z) {
		return (x & 1L) << 31 | (x >> 1 & 63L) << 43 | (y & 255L) << 49 | (z & 127L) << 57;
	}

	/** Kind, layer and color in one number of 9 bits that is never 0. */
	static int code(int kind, AreaMesh.Layer layer, int color) {
		return kind | layer.ordinal() << 2 | color << 4;
	}

	static long code(int code) {
		return (long) code << CODE;
	}

	static long position(float x, float y, float z) {
		return pack(x) | pack(y) << 11 | pack(z) << 32;
	}

	private static long pack(float value) {
		return Math.clamp(Math.round((value + OFFSET) * SCALE), 0, 2047);
	}

	static float x(long corner) {
		return (corner & 2047) / SCALE - OFFSET;
	}

	static float y(long corner) {
		return (corner >>> 11 & 2047) / SCALE - OFFSET;
	}

	static float z(long corner) {
		return (corner >>> 32 & 2047) / SCALE - OFFSET;
	}

	static int kind(long corner) {
		return (int) (corner >>> CODE) & 3;
	}

	static int layer(long corner) {
		return (int) (corner >>> CODE + 2) & 3;
	}

	/** See {@link dev.rightshand.region.RegionColor}. */
	static int color(long corner) {
		return (int) (corner >>> CODE + 4) & 31;
	}
}
