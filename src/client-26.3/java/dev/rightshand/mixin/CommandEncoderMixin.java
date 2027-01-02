package dev.rightshand.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import dev.rightshand.render.HandPicture;
import dev.rightshand.render.PunchyLiteHands;
import org.spongepowered.asm.mixin.Mixin;

/** Only does something if Punchy! Lite is installed, see {@link PunchyLiteHands}. */
@Mixin(FrontendCommandEncoder.class)
public abstract class CommandEncoderMixin {
	@WrapMethod(method = "createRenderPass(Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;)Lcom/mojang/renderpearl/api/commands/RenderPass;")
	private RenderPass rightshand$startHands(RenderPassDescriptor descriptor, Operation<RenderPass> original) {
		boolean hands = PunchyLiteHands.fading() && HandPicture.prepare((CommandEncoder) this, descriptor);
		RenderPass pass = original.call(descriptor);
		if (hands) ((HandPicture.Target) pass).rightshand$start();
		return pass;
	}
}
