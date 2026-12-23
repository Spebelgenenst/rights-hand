package dev.rightshand.mixin.xaero;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.rightshand.map.MapMods;
import dev.rightshand.map.WorldMapWaypoints;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import xaero.map.mods.SupportXaeroMinimap;
import xaero.map.mods.gui.Waypoint;

/** Xaero's World Map only asks the minimap for the waypoints that are also in the list. */
@Pseudo
@Mixin(value = SupportXaeroMinimap.class, remap = false)
public abstract class WorldMapWaypointsMixin {
	/** The dimension that is on the map. */
	@Shadow
	private ResourceKey<Level> mapDimId;

	/** The list next to the map uses another method. */
	@ModifyReturnValue(method = "getWaypoints", at = @At("RETURN"))
	private ArrayList<Waypoint> rightshand$addRegions(ArrayList<Waypoint> waypoints) {
		Level level = Minecraft.getInstance().level;
		if (waypoints == null || level == null || this.mapDimId != level.dimension()) return waypoints;
		return MapMods.attemptNames(() -> WorldMapWaypoints.with(waypoints), waypoints);
	}
}
