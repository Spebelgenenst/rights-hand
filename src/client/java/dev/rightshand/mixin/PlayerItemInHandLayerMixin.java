package dev.rightshand.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.rightshand.render.FadingCollector;
import dev.rightshand.render.HandVisibility;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Fades the held item in third person. */
@Mixin(PlayerItemInHandLayer.class)
public abstract class PlayerItemInHandLayerMixin {
	@ModifyVariable(
			method = "submitArmWithItem(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
			at = @At("HEAD"), argsOnly = true)
	private SubmitNodeCollector rightshand$fadeItem(SubmitNodeCollector collector, @Local(argsOnly = true) AvatarRenderState state,
			@Local(argsOnly = true) HumanoidArm arm) {
		return FadingCollector.of(collector, state.getDataOrDefault(HandVisibility.KEY, HandVisibility.NORMAL).item(arm));
	}
}
