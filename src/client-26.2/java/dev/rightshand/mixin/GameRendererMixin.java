package dev.rightshand.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.rightshand.render.GameHands;
import dev.rightshand.render.PunchyLiteHands;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Only does something if Punchy! Lite is installed, see {@link PunchyLiteHands}. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@WrapOperation(method = "renderItemInHand", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;submitHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/player/LocalPlayer;I)V"))
	private void rightshand$replaceHands(ItemInHandRenderer renderer, float partialTicks, PoseStack poseStack, SubmitNodeCollector collector,
			LocalPlayer player, int lightCoords, Operation<Void> original) {
		if (PunchyLiteHands.replaced()) {
			((GameHands) renderer).rightshand$submit(partialTicks, poseStack, collector, player, lightCoords);
		} else {
			original.call(renderer, partialTicks, poseStack, collector, player, lightCoords);
		}
	}
}
