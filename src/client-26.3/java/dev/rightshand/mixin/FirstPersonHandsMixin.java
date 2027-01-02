package dev.rightshand.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.rightshand.render.FadingCollector;
import dev.rightshand.render.GameHands;
import dev.rightshand.render.HandVisibility;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Fades held items in first person. The arms are handled in AvatarRendererMixin. */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class FirstPersonHandsMixin implements GameHands {
	@Shadow
	private void submitArmWithItem(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands, float partialTicks, float xRot,
			InteractionHand hand, float attack, ItemStack item, float inverseArmHeight, PoseStack poseStack, SubmitNodeCollector collector,
			int lightCoords) { }

	/** The same as submitHandsWithItems of the game. */
	@Override
	public void rightshand$submit(float partialTicks, PoseStack poseStack, SubmitNodeCollector collector, PlayerRenderState player,
			FirstPersonHandsAndItemsRenderState hands) {
		AvatarRenderState avatar = player.avatarRenderState;
		if (avatar == null || hands.handRenderSelection == null) return;
		poseStack.rotateDegrees(Axis.XP, (hands.viewXRot - hands.xBob) * 0.1F);
		poseStack.rotateDegrees(Axis.YP, (hands.viewYRot - hands.yBob) * 0.1F);
		if (hands.handRenderSelection.renderMainHand) {
			float height = hands.mainHandSwapScale * (1 - Mth.lerp(partialTicks, hands.oldMainHandHeight, hands.mainHandHeight));
			this.submitArmWithItem(player, hands, partialTicks, avatar.xRot, InteractionHand.MAIN_HAND,
					hands.attackHand == InteractionHand.MAIN_HAND ? avatar.swingAnimation : 0, hands.mainHandItem, height, poseStack, collector,
					avatar.lightCoords);
		}
		if (hands.handRenderSelection.renderOffHand) {
			float height = hands.offHandSwapScale * (1 - Mth.lerp(partialTicks, hands.oldOffHandHeight, hands.offHandHeight));
			this.submitArmWithItem(player, hands, partialTicks, avatar.xRot, InteractionHand.OFF_HAND,
					hands.attackHand == InteractionHand.OFF_HAND ? avatar.swingAnimation : 0, hands.offHandItem, height, poseStack, collector,
					avatar.lightCoords);
		}
	}

	@WrapOperation(method = "submitArmWithItem", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
	private void rightshand$fadeItem(ItemStackRenderState item, PoseStack poseStack, SubmitNodeCollector collector, int light, int overlay,
			int outline, Operation<Void> original, @Local(argsOnly = true) InteractionHand hand) {
		original.call(item, poseStack, rightshand$fade(collector, hand == InteractionHand.MAIN_HAND), light, overlay, outline);
	}

	/** Maps are not drawn like other items. The method was renamed in 26.4. */
	@ModifyVariable(method = {"renderMap", "submitMap"}, at = @At("HEAD"), argsOnly = true)
	private SubmitNodeCollector rightshand$fadeMap(SubmitNodeCollector collector, @Local(argsOnly = true) boolean mainHand) {
		return rightshand$fade(collector, mainHand);
	}

	@Unique
	private static SubmitNodeCollector rightshand$fade(SubmitNodeCollector collector, boolean mainHand) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null) return collector;
		HumanoidArm mainArm = minecraft.player.getMainArm();
		return FadingCollector.of(collector, HandVisibility.firstPerson(mainArm).item(mainHand ? mainArm : mainArm.getOpposite()));
	}
}
