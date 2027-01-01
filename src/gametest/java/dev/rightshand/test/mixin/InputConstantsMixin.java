package dev.rightshand.test.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Before a test all options are reset. Punchy adds its keys so late that nobody knows their default, which crashes the game. */
@Mixin(InputConstants.class)
public abstract class InputConstantsMixin {
	@Inject(method = "getKey(Ljava/lang/String;)Lcom/mojang/blaze3d/platform/InputConstants$Key;", at = @At("HEAD"), cancellable = true)
	private static void rightshand$noDefault(String name, CallbackInfoReturnable<InputConstants.Key> result) {
		if (name == null) result.setReturnValue(InputConstants.UNKNOWN);
	}
}
