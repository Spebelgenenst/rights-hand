package dev.rightshand.render;

/**
 * One corner of a face or one end of a line, packed into 8 bytes. That is also how the graphics card gets it.
 *
 * <pre>
 * bits  0-11, 12-23, 32-43  x, y, z inside of the section, see SCALE
 * bits 24-31, 48-55, 56-63  the lowest 8 bits of the section's x, y, z
 * bits 44-45                the kind of area
 * bits 46-47                the layer
 * </pre>
 */
final class Corner {
	/** Exact for everything that Minecraft builds from 16 pixels per block. */
	private static final float SCALE = 128;
	/** Shapes can reach a little out of their section. */
	private static final float OFFSET = 8;

	private Corner() { }

	/** The part that is the same everywhere in a section. */
	static long section(int x, int y, int z) {
		return (x & 255L) << 24 | (y & 255L) << 48 | (z & 255L) << 56;
	}

	static long kind(int kind, AreaMesh.Layer layer) {
		return (long) kind << 44 | (long) layer.ordinal() << 46;
	}

	static long position(float x, float y, float z) {
		return pack(x) | pack(y) << 12 | pack(z) << 32;
	}

	private static long pack(float value) {
		return Math.clamp(Math.round((value + OFFSET) * SCALE), 0, 4095);
	}

	static float x(long corner) {
		return (corner & 4095) / SCALE - OFFSET;
	}

	static float y(long corner) {
		return (corner >>> 12 & 4095) / SCALE - OFFSET;
	}

	static float z(long corner) {
		return (corner >>> 32 & 4095) / SCALE - OFFSET;
	}

	static int kind(long corner) {
		return (int) (corner >>> 44) & 3;
	}

	static int layer(long corner) {
		return (int) (corner >>> 46) & 3;
	}
}
