package dev.rightshand.map;

/**
 * The name of a region at a place in the world.
 *
 * @param fixedHeight whether y matters, otherwise it is at the height of the player
 * @param color       see {@link dev.rightshand.region.RegionColor}
 */
public record RegionLabel(String name, int x, int y, int z, boolean fixedHeight, int color) { }
