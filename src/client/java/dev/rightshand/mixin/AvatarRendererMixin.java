package dev.rightshand.mixin;

import dev.rightshand.OtherPlayers;
import dev.rightshand.render.FadingCollector;
import dev.rightshand.render.HandVisibility;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
	/** Third person: decides per frame how a player looks. */
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
	private void rightshand$chooseVisibility(Avatar entity, AvatarRenderState state, float partialTicks, CallbackInfo info) {
		Minecraft minecraft = Minecraft.getInstance();
		HandVisibility visibility = HandVisibility.NORMAL;
		if (entity instanceof RemotePlayer other) {
			visibility = HandVisibility.thirdPerson(state.mainArm, OtherPlayers.fade(other));
		} else if (entity == minecraft.player && !minecraft.options.getCameraType().isFirstPerson()) {
			visibility = HandVisibility.thirdPerson(state.mainArm);
		}
		state.setData(HandVisibility.KEY, visibility);
	}

	// First person: the bare arms, also the ones that hold a map. The methods were renamed in 26.4.

	@ModifyVariable(method = {"renderRightHand", "submitRightHand"}, at = @At("HEAD"), argsOnly = true)
	private SubmitNodeCollector rightshand$fadeRightArm(SubmitNodeCollector collector) {
		return rightshand$fadeArm(collector, HumanoidArm.RIGHT);
	}

	@ModifyVariable(method = {"renderLeftHand", "submitLeftHand"}, at = @At("HEAD"), argsOnly = true)
	private SubmitNodeCollector rightshand$fadeLeftArm(SubmitNodeCollector collector) {
		return rightshand$fadeArm(collector, HumanoidArm.LEFT);
	}

	@Unique
	private static SubmitNodeCollector rightshand$fadeArm(SubmitNodeCollector collector, HumanoidArm arm) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null) return collector;
		return FadingCollector.of(collector, HandVisibility.firstPerson(minecraft.player.getMainArm()).arm(arm));
	}
}
