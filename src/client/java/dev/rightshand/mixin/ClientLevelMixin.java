package dev.rightshand.mixin;

import dev.rightshand.render.AreaOverlay;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notices changed blocks, because the overlay lies on them. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
	@Inject(method = "sendBlockUpdated", at = @At("TAIL"))
	private void rightshand$blockChanged(BlockPos position, BlockState before, BlockState after, int flags, CallbackInfo info) {
		AreaOverlay.blockChanged(position);
	}
}
