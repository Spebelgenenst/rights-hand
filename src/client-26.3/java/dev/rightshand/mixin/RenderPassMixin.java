package dev.rightshand.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import dev.rightshand.render.HandPicture;
import dev.rightshand.render.PunchyLiteHands;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only does something if Punchy! Lite is installed, see {@link PunchyLiteHands}. */
@Mixin(FrontendRenderPass.class)
public abstract class RenderPassMixin implements PunchyLiteHands.Canvas, HandPicture.Target {
	@Unique
	private PunchyLiteHands.@Nullable Pass rightshand$hands;
	@Unique
	private @Nullable CompiledRenderPipeline rightshand$pipeline;
	/** What the one who draws set: x, y, width and height. */
	@Unique
	private int @Nullable [] rightshand$scissor;

	@Shadow
	public abstract void setPipeline(CompiledRenderPipeline pipeline);

	@Shadow
	public abstract void enableScissor(int x, int y, int width, int height);

	@Shadow
	public abstract void disableScissor();

	@Override
	public void rightshand$start() {
		this.rightshand$hands = new PunchyLiteHands.Pass(this);
	}

	@Inject(method = "setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;)V", at = @At("HEAD"))
	private void rightshand$rememberTexture(String name, GpuTextureView texture, GpuSampler sampler, CallbackInfo info) {
		if (this.rightshand$hands != null && texture != null) {
			this.rightshand$hands.texture(name, texture.texture(), texture.texture().getLabel());
		}
	}

	@Inject(method = "setPipeline", at = @At("HEAD"))
	private void rightshand$rememberPipeline(CompiledRenderPipeline pipeline, CallbackInfo info) {
		if (this.rightshand$hands != null) this.rightshand$pipeline = pipeline;
	}

	@Inject(method = "enableScissor", at = @At("HEAD"))
	private void rightshand$rememberScissor(int x, int y, int width, int height, CallbackInfo info) {
		if (this.rightshand$hands != null) this.rightshand$scissor = new int[] {x, y, width, height};
	}

	@Inject(method = "disableScissor", at = @At("HEAD"))
	private void rightshand$forgetScissor(CallbackInfo info) {
		if (this.rightshand$hands != null) this.rightshand$scissor = null;
	}

	@Inject(method = {"draw*", "drawIndexed*", "multiDraw*", "multiDrawIndexed*", "drawIndirect*", "drawIndexedIndirect*", "drawMultipleIndexed*"},
			at = @At("HEAD"), cancellable = true)
	private void rightshand$beforeDraw(CallbackInfo info) {
		if (this.rightshand$hands != null && !this.rightshand$hands.beforeDraw()) info.cancel();
	}

	@Inject(method = {"draw*", "drawIndexed*", "multiDraw*", "multiDrawIndexed*", "drawIndirect*", "drawIndexedIndirect*", "drawMultipleIndexed*"},
			at = @At("RETURN"))
	private void rightshand$afterDraw(CallbackInfo info) {
		if (this.rightshand$hands != null) this.rightshand$hands.afterDraw();
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void rightshand$finishHands(CallbackInfo info) {
		PunchyLiteHands.Pass hands = this.rightshand$hands;
		if (hands == null) return;
		hands.finish();
		this.rightshand$hands = null;
	}

	@Override
	public void rightshand$limit(int x, int width) {
		// Who draws only a part of the screen already knows better
		if (this.rightshand$scissor == null) this.rightshand$own(() -> this.enableScissor(x, 0, width, HandPicture.height()));
	}

	@Override
	public void rightshand$unlimit() {
		if (this.rightshand$scissor == null) this.rightshand$own(this::disableScissor);
	}

	@Override
	public void rightshand$cover(PunchyLiteHands.Layer layer, float strength, int x, int width) {
		if (width <= 0) return;
		this.rightshand$own(() -> {
			this.enableScissor(x, 0, width, HandPicture.height());
			HandPicture.draw((RenderPass) this, layer, strength);
			int[] scissor = this.rightshand$scissor;
			if (scissor == null) {
				this.disableScissor();
			} else {
				this.enableScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
			}
			if (this.rightshand$pipeline != null) this.setPipeline(this.rightshand$pipeline);
		});
	}

	/** Does something that is not part of the hands. */
	@Unique
	private void rightshand$own(Runnable action) {
		PunchyLiteHands.Pass hands = this.rightshand$hands;
		this.rightshand$hands = null;
		action.run();
		this.rightshand$hands = hands;
	}
}
