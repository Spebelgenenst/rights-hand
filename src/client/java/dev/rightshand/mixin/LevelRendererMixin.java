package dev.rightshand.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.rightshand.RightsHandClient;
import dev.rightshand.render.AreaOverlay;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the overlay. Fabric's event for this has another signature in each Minecraft version. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@Inject(method = "submitTransientBlocks", at = @At("TAIL"))
	private void rightshand$submitOverlay(PoseStack poseStack, SubmitNodeCollector collector, LevelRenderState state, CallbackInfo info) {
		AreaOverlay.submit(poseStack, collector, state.cameraRenderState, RightsHandClient.config());
	}
}
