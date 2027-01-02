package dev.rightshand.mixin;

import dev.rightshand.render.PunchyLiteHands;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only does something if Punchy! Lite is installed, see {@link PunchyLiteHands}. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Inject(method = "renderItemInHand", at = @At("HEAD"))
	private void rightshand$beginHands(CallbackInfo info) {
		PunchyLiteHands.begin();
	}

	@Inject(method = "renderItemInHand", at = @At("RETURN"))
	private void rightshand$endHands(CallbackInfo info) {
		PunchyLiteHands.end();
	}
}
