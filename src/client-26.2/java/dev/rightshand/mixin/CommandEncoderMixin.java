package dev.rightshand.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderPassDescriptor;
import dev.rightshand.render.HandPicture;
import dev.rightshand.render.PunchyLiteHands;
import org.spongepowered.asm.mixin.Mixin;

/** Only does something if Punchy! Lite is installed, see {@link PunchyLiteHands}. */
@Mixin(CommandEncoder.class)
public abstract class CommandEncoderMixin {
	@WrapMethod(method = "createRenderPass(Lcom/mojang/blaze3d/systems/RenderPassDescriptor;)Lcom/mojang/blaze3d/systems/RenderPass;")
	private RenderPass rightshand$startHands(RenderPassDescriptor descriptor, Operation<RenderPass> original) {
		boolean hands = PunchyLiteHands.fading() && HandPicture.prepare((CommandEncoder) (Object) this, descriptor);
		RenderPass pass = original.call(descriptor);
		if (hands) ((HandPicture.Target) (Object) pass).rightshand$start();
		return pass;
	}
}
