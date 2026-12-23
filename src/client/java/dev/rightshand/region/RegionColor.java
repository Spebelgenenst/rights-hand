package dev.rightshand.region;

/**
 * The colors a region can have when each region has its own. They are the ones of the waypoints in Xaero's Minimap,
 * which knows no others. A color is a number from 1 to {@link #COUNT}, 0 means that there is none.
 */
public final class RegionColor {
	/** Red, green and blue as one number, in the order of Xaero's Minimap. Also in {@code tint.vsh}. */
	private static final int[] COLORS = {
			0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA, 0x555555, 0x5555FF, 0x55FF55,
			0x55FFFF, 0xFF0000, 0xFF55FF, 0xFFFF55, 0xFFFFFF, 0xFF00FF, 0x9AC0CD, 0xBFFF00, 0xFF69B4, 0x8B4513
	};
	public static final int COUNT = COLORS.length;

	private RegionColor() { }

	/** Always the same for the same name. Names that only differ in the last digit get different colors. */
	public static int of(String id) {
		return Math.floorMod(id.hashCode(), COUNT) + 1;
	}

	public static int rgb(int color) {
		return COLORS[color - 1];
	}

	/** The color that looks most like this one. */
	public static int closest(int rgb) {
		int best = 1;
		double bestDistance = Double.MAX_VALUE;
		for (int color = 1; color <= COUNT; color++) {
			int other = rgb(color);
			double red = (rgb >> 16 & 0xFF) - (other >> 16 & 0xFF);
			double green = (rgb >> 8 & 0xFF) - (other >> 8 & 0xFF);
			double blue = (rgb & 0xFF) - (other & 0xFF);
			// Eyes see small differences in some colors better than in others
			double middle = ((rgb >> 16 & 0xFF) + (other >> 16 & 0xFF)) / 2.0;
			double distance = (2 + middle / 256) * red * red + 4 * green * green + (2 + (255 - middle) / 256) * blue * blue;
			if (distance < bestDistance) {
				bestDistance = distance;
				best = color;
			}
		}
		return best;
	}
}
