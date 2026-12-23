package dev.rightshand.map;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import xaero.map.mods.gui.Waypoint;

/** Adds the names of the regions to the waypoints on Xaero's World Map, but not to the list next to the map. */
public final class WorldMapWaypoints {
	private static List<Waypoint> before;
	private static List<?> regions;
	private static ArrayList<Waypoint> together;

	private WorldMapWaypoints() { }

	/** @param waypoints what the map would show otherwise */
	public static ArrayList<Waypoint> with(ArrayList<Waypoint> waypoints) {
		if (RegionWaypoints.all().isEmpty()) return waypoints;
		if (before == waypoints && regions == RegionWaypoints.all()) return together;
		ArrayList<Waypoint> result = new ArrayList<>(waypoints);
		for (var waypoint : RegionWaypoints.all()) result.add(new Waypoint(waypoint, false, "", 1));
		// The map expects this order
		Collections.sort(result);
		before = waypoints;
		regions = RegionWaypoints.all();
		together = result;
		return result;
	}
}
