package dev.rightshand.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.rightshand.render.FadingCollector;
import dev.rightshand.render.HandVisibility;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Fades held items in first person. The arms are handled in AvatarRendererMixin. */
@Mixin(ItemInHandRenderer.class)
public abstract class FirstPersonHandsMixin {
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
