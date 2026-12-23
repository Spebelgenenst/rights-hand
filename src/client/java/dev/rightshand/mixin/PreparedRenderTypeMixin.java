package dev.rightshand.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.rightshand.render.FaceStore;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Draws the stored faces of the overlay where the game would draw an empty one. */
@Mixin(PreparedRenderType.class)
public abstract class PreparedRenderTypeMixin {
	@Shadow
	@Final
	private String name;

	@WrapOperation(method = "draw", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/RenderPass;drawIndexed(IIIII)V"))
	private void rightshand$drawStoredFaces(RenderPass pass, int indexCount, int instances, int firstIndex, int baseVertex, int firstInstance,
			Operation<Void> original) {
		if (FaceStore.isOwn(this.name)) {
			FaceStore.draw(pass);
		} else {
			original.call(pass, indexCount, instances, firstIndex, baseVertex, firstInstance);
		}
	}

	// A graphics card that does not like our shader must not crash the game

	@WrapMethod(method = "drawFromBuffer")
	private void rightshand$tryDraw(StagedVertexBuffer.ExecuteInfo info, RenderPass pass, Operation<Void> original) {
		try {
			original.call(info, pass);
		} catch (RuntimeException e) {
			if (!FaceStore.isOwn(this.name)) throw e;
			this.rightshand$giveUp(pass, e);
		}
	}

	@WrapMethod(method = "drawFromBufferOit")
	private void rightshand$tryDrawOit(StagedVertexBuffer.ExecuteInfo info, OitStage stage, RenderPass pass, Operation<Void> original) {
		try {
			original.call(info, stage, pass);
		} catch (RuntimeException e) {
			if (!FaceStore.isOwn(this.name)) throw e;
			this.rightshand$giveUp(pass, e);
		}
	}

	@Unique
	private void rightshand$giveUp(RenderPass pass, RuntimeException reason) {
		FaceStore.fail(reason);
		// Opened by the method that did not get to its end
		pass.popDebugGroup();
	}
}
