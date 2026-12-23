package dev.rightshand.map;

import dev.rightshand.RightsHandClient;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.resources.Identifier;
import xaero.common.minimap.waypoints.Waypoint;
import xaero.hud.minimap.BuiltInHudModules;
import xaero.hud.minimap.module.MinimapSession;
import xaero.hud.minimap.waypoint.WaypointColor;
import xaero.hud.minimap.world.MinimapWorldManager;

/**
 * Shows the names of regions as waypoints of Xaero's Minimap. It keeps the waypoints of other mods apart from the ones
 * of the player, so they are neither saved nor in the list of waypoints.
 */
public final class RegionWaypoints {
	private static final Identifier ORIGIN = Identifier.fromNamespaceAndPath(RightsHandClient.ID, "regions");

	/** Another one for each server. */
	private static MinimapWorldManager manager;
	private static List<RegionLabel> labels = List.of();
	private static List<Waypoint> waypoints = List.of();

	private RegionWaypoints() { }

	static void show(List<RegionLabel> now) {
		MinimapSession session = BuiltInHudModules.MINIMAP.getCurrentSession();
		MinimapWorldManager current = session == null ? null : session.getWorldManager();
		if (current == manager && now.equals(labels)) return;
		manager = current;
		labels = now;
		waypoints = now.stream().map(RegionWaypoints::waypoint).toList();
		if (current == null) return;
		Int2ObjectMap<Waypoint> shown = current.getCustomWaypoints(ORIGIN);
		shown.clear();
		for (Waypoint waypoint : waypoints) shown.put(shown.size(), waypoint);
	}

	private static Waypoint waypoint(RegionLabel label) {
		String letter = label.name().substring(0, 1).toUpperCase(Locale.ROOT);
		Waypoint waypoint = new Waypoint(label.x(), label.y(), label.z(), label.name(), letter, WaypointColor.fromIndex(label.color() - 1));
		waypoint.setYIncluded(label.fixedHeight());
		// So nobody can edit it
		waypoint.setThirdPartyOrigin(ORIGIN);
		return waypoint;
	}

	public static boolean isRegion(Waypoint waypoint) {
		return ORIGIN.equals(waypoint.getThirdPartyOrigin());
	}

	static List<Waypoint> all() {
		return waypoints;
	}
}
