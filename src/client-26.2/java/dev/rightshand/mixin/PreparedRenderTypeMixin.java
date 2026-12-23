package dev.rightshand.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import dev.rightshand.render.FaceStore;
import net.minecraft.client.renderer.StagedVertexBuffer;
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
	private RenderPipeline pipeline;

	@WrapOperation(method = "drawFromBuffer(Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/IndexType;III)V",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderPass;drawIndexed(IIIII)V"))
	private void rightshand$drawStoredFaces(RenderPass pass, int indexCount, int instances, int firstIndex, int baseVertex, int firstInstance,
			Operation<Void> original) {
		if (this.rightshand$isOwn()) {
			FaceStore.draw(pass);
		} else {
			original.call(pass, indexCount, instances, firstIndex, baseVertex, firstInstance);
		}
	}

	/** A graphics card that does not like our shader must not crash the game. */
	@WrapMethod(method = "drawFromBuffer(Lnet/minecraft/client/renderer/StagedVertexBuffer$ExecuteInfo;)V")
	private void rightshand$tryDraw(StagedVertexBuffer.ExecuteInfo info, Operation<Void> original) {
		try {
			original.call(info);
		} catch (RuntimeException e) {
			if (!FaceStore.fail(this.pipeline.getLocation().toString(), e)) throw e;
		}
	}

	@Unique
	private boolean rightshand$isOwn() {
		return FaceStore.isOwn(this.pipeline.getLocation().toString());
	}
}
