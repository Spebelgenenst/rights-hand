package dev.rightshand.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.rightshand.render.FadingCollector;
import dev.rightshand.render.GameHands;
import dev.rightshand.render.HandVisibility;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Fades held items in first person. The arms are handled in AvatarRendererMixin. */
@Mixin(ItemInHandRenderer.class)
public abstract class FirstPersonHandsMixin implements GameHands {
	@Shadow
	@Final
	private ItemModelResolver itemModelResolver;
	@Shadow
	private ItemStack mainHandItem;
	@Shadow
	private ItemStack offHandItem;
	@Shadow
	private float mainHandHeight;
	@Shadow
	private float oMainHandHeight;
	@Shadow
	private float offHandHeight;
	@Shadow
	private float oOffHandHeight;

	@Shadow
	private void submitArmWithItem(AbstractClientPlayer player, float partialTicks, float xRot, InteractionHand hand, float attack,
			ItemStack item, float inverseArmHeight, PoseStack poseStack, SubmitNodeCollector collector, int lightCoords) { }

	/** The same as submitHandsWithItems of the game. */
	@Override
	public void rightshand$submit(float partialTicks, PoseStack poseStack, SubmitNodeCollector collector, LocalPlayer player, int lightCoords) {
		float attack = player.getAttackAnim(partialTicks);
		boolean mainAttacks = player.swingingArm != InteractionHand.OFF_HAND;
		float xRot = player.getXRot(partialTicks);
		float xBob = Mth.lerp(partialTicks, player.xBobO, player.xBob);
		float yBob = Mth.lerp(partialTicks, player.yBobO, player.yBob);
		poseStack.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partialTicks) - xBob) * 0.1F));
		poseStack.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partialTicks) - yBob) * 0.1F));
		InteractionHand only = rightshand$onlyHand(player);
		if (only != InteractionHand.OFF_HAND) {
			float height = this.itemModelResolver.swapAnimationScale(this.mainHandItem)
					* (1 - Mth.lerp(partialTicks, this.oMainHandHeight, this.mainHandHeight));
			this.submitArmWithItem(player, partialTicks, xRot, InteractionHand.MAIN_HAND, mainAttacks ? attack : 0, this.mainHandItem, height,
					poseStack, collector, lightCoords);
		}
		if (only != InteractionHand.MAIN_HAND) {
			float height = this.itemModelResolver.swapAnimationScale(this.offHandItem)
					* (1 - Mth.lerp(partialTicks, this.oOffHandHeight, this.offHandHeight));
			this.submitArmWithItem(player, partialTicks, xRot, InteractionHand.OFF_HAND, mainAttacks ? 0 : attack, this.offHandItem, height,
					poseStack, collector, lightCoords);
		}
	}

	/** Bows and crossbows hide the other hand. The same as evaluateWhichHandsToRender of the game. @return null for both */
	@Unique
	private static InteractionHand rightshand$onlyHand(LocalPlayer player) {
		ItemStack main = player.getMainHandItem();
		ItemStack off = player.getOffhandItem();
		if (!rightshand$isBow(main) && !rightshand$isBow(off)) return null;
		if (!player.isUsingItem()) return CrossbowItem.isCharged(main) && main.is(Items.CROSSBOW) ? InteractionHand.MAIN_HAND : null;
		if (rightshand$isBow(player.getUseItem())) return player.getUsedItemHand();
		boolean loaded = off.is(Items.CROSSBOW) && CrossbowItem.isCharged(off);
		return player.getUsedItemHand() == InteractionHand.MAIN_HAND && loaded ? InteractionHand.MAIN_HAND : null;
	}

	@Unique
	private static boolean rightshand$isBow(ItemStack item) {
		return item.is(Items.BOW) || item.is(Items.CROSSBOW);
	}

	@ModifyArg(method = "submitArmWithItem", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V"))
	private SubmitNodeCollector rightshand$fadeItem(SubmitNodeCollector collector, @Local(argsOnly = true) InteractionHand hand) {
		HumanoidArm mainArm = rightshand$mainArm();
		return rightshand$fade(collector, hand == InteractionHand.MAIN_HAND ? mainArm : mainArm.getOpposite());
	}

	// Maps are not drawn like other items

	@ModifyArg(method = "renderOneHandedMap", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderMap(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/world/item/ItemStack;)V"))
	private SubmitNodeCollector rightshand$fadeMap(SubmitNodeCollector collector, @Local(argsOnly = true) HumanoidArm arm) {
		return rightshand$fade(collector, arm);
	}

	@ModifyArg(method = "renderTwoHandedMap", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderMap(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/world/item/ItemStack;)V"))
	private SubmitNodeCollector rightshand$fadeLargeMap(SubmitNodeCollector collector) {
		return rightshand$fade(collector, rightshand$mainArm());
	}

	@Unique
	private static HumanoidArm rightshand$mainArm() {
		return Minecraft.getInstance().player.getMainArm();
	}

	@Unique
	private static SubmitNodeCollector rightshand$fade(SubmitNodeCollector collector, HumanoidArm arm) {
		return FadingCollector.of(collector, HandVisibility.firstPerson(rightshand$mainArm()).item(arm));
	}
}
