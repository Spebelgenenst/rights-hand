package dev.rightshand.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.rightshand.render.GameHands;
import dev.rightshand.render.PunchyLiteHands;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Only does something if Punchy! Lite is installed, see {@link PunchyLiteHands}. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@WrapOperation(method = "renderItemInHand", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;submitHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/level/FirstPersonHandsAndItemsRenderState;)V"))
	private void rightshand$replaceHands(FirstPersonHandsAndItemsRenderer renderer, float partialTicks, PoseStack poseStack, SubmitNodeCollector collector,
			PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands, Operation<Void> original) {
		if (PunchyLiteHands.replaced()) {
			((GameHands) renderer).rightshand$submit(partialTicks, poseStack, collector, player, hands);
		} else {
			original.call(renderer, partialTicks, poseStack, collector, player, hands);
		}
	}
}
