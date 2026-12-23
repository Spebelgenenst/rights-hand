package dev.rightshand.mixin;

import dev.rightshand.render.AreaOverlay;
import dev.rightshand.render.FaceStore;
import dev.rightshand.render.GridOverlay;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The overlay copies a render type that sorts all its faces in each frame, which it does not need. */
@Mixin(RenderType.class)
public abstract class RenderTypeMixin {
	@Inject(method = "sortOnUpload", at = @At("HEAD"), cancellable = true)
	private void rightshand$doNotSortOverlay(CallbackInfoReturnable<Boolean> info) {
		if ((Object) this == AreaOverlay.tint() || GridOverlay.isOwn(this)) info.setReturnValue(false);
	}

	/** The faces of the overlay are stored in an own format, which the game cannot build the empty face in. */
	@Inject(method = "format", at = @At("HEAD"), cancellable = true)
	private void rightshand$buildEmptyFace(CallbackInfoReturnable<Object> info) {
		if (FaceStore.isOwn(this)) info.setReturnValue(FaceStore.emptyFormat());
	}
}
