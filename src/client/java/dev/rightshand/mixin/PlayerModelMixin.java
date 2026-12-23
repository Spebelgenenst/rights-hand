package dev.rightshand.mixin;

import dev.rightshand.render.HandVisibility;
import dev.rightshand.render.PlayerBody;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaves the arm out of the player model. Armor uses the same class, but keeps its sleeves. */
@Mixin(PlayerModel.class)
public abstract class PlayerModelMixin implements PlayerBody {
	@Unique
	private boolean rightshand$body;

	@Override
	public void rightshand$setBody() {
		this.rightshand$body = true;
	}

	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
	private void rightshand$removeArm(AvatarRenderState state, CallbackInfo info) {
		if (!this.rightshand$body) return;
		HandVisibility visibility = state.getDataOrDefault(HandVisibility.KEY, HandVisibility.NORMAL);
		if (visibility == HandVisibility.NORMAL) return;
		PlayerModel model = (PlayerModel) (Object) this;
		if (visibility.rightArm() < 1) model.rightArm.visible = false;
		if (visibility.leftArm() < 1) model.leftArm.visible = false;
	}
}
