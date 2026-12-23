package dev.rightshand.mixin;

import com.mojang.brigadier.tree.RootCommandNode;
import dev.rightshand.RightsHandClient;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Notices whether the server has the {@code /rg} command, so the mod stays quiet everywhere else.
 * The client keeps its command list in different places depending on the version, but always builds it here.
 */
@Mixin(ClientboundCommandsPacket.class)
public abstract class ClientboundCommandsPacketMixin {
	@Inject(method = "getRoot", at = @At("RETURN"))
	private void rightshand$lookForRegionCommand(CallbackInfoReturnable<RootCommandNode<?>> info) {
		RightsHandClient.setCommandListed(info.getReturnValue().getChild("rg") != null);
	}
}
