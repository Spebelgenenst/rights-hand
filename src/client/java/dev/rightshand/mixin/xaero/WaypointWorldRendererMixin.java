package dev.rightshand.mixin.xaero;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.rightshand.map.RegionWaypoints;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import xaero.common.minimap.waypoints.Waypoint;
import xaero.hud.minimap.waypoint.render.world.WaypointWorldRenderer;

/** Usually there is only a letter until you look at a waypoint. Regions always show their name, but only in the world. */
@Pseudo
@Mixin(value = WaypointWorldRenderer.class, remap = false)
public abstract class WaypointWorldRendererMixin {
	@ModifyExpressionValue(method = "renderIcon", at = @At(value = "INVOKE", target = "Lxaero/common/minimap/waypoints/Waypoint;getInitials()Ljava/lang/String;"))
	private String rightshand$showName(String letter, @Local(argsOnly = true) Waypoint waypoint) {
		return RegionWaypoints.isRegion(waypoint) ? waypoint.getName() : letter;
	}

	/** Not a second time below. */
	@ModifyExpressionValue(method = "renderElement(Lxaero/common/minimap/waypoints/Waypoint;ZZDFDDLxaero/hud/minimap/element/render/MinimapElementRenderInfo;Lxaero/hud/minimap/element/render/MinimapElementGraphics;Lxaero/lib/client/graphics/XaeroBufferProvider;)Z",
			at = @At(value = "INVOKE", target = "Lxaero/common/minimap/waypoints/Waypoint;getLocalizedName()Ljava/lang/String;"))
	private String rightshand$hideLabel(String name, @Local(argsOnly = true) Waypoint waypoint) {
		return RegionWaypoints.isRegion(waypoint) ? null : name;
	}
}
