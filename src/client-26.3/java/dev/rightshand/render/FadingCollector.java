package dev.rightshand.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.world.item.ItemDisplayContext;
import org.jspecify.annotations.Nullable;

/** Passes everything on to the real collector, but with less opacity. Here is what differs between Minecraft versions. */
public class FadingCollector extends FadingBase {
	private FadingCollector(OrderedSubmitNodeCollector target, float alpha) {
		super(target, alpha);
	}

	/** @return the collector itself for full opacity, otherwise one that fades or drops what it gets */
	public static SubmitNodeCollector of(SubmitNodeCollector target, float alpha) {
		return alpha >= 1 || PunchyLiteHands.fading() ? target : new Root(target, alpha);
	}

	private static final class Root extends FadingCollector implements SubmitNodeCollector {
		private final SubmitNodeCollector target;

		private Root(SubmitNodeCollector target, float alpha) {
			super(target, alpha);
			this.target = target;
		}

		@Override
		public OrderedSubmitNodeCollector order(int order) {
			return new FadingCollector(this.target.order(order), this.alpha);
		}
	}

	@Override
	protected VertexConsumer fading(VertexConsumer buffer) {
		return new FadingVertices(buffer) {
			@Override
			public VertexConsumer setUv3(float u, float v) {
				this.buffer.setUv3(u, v);
				return this;
			}
		};
	}

	static <S> void submitModel(SubmitNodeCollector collector, Model<? super S> model, S state, PoseStack poseStack, RenderType renderType,
			int lightCoords, int overlayCoords, int color, int outlineColor) {
		collector.submitModel(model, state, poseStack, renderType, lightCoords, overlayCoords, color, null, outlineColor);
	}

	@Override
	public <S> void submitModel(Model<? super S> model, S state, PoseStack poseStack, RenderType renderType, int lightCoords,
			int overlayCoords, int tintedColor, @Nullable UvMapping uvMapping, int outlineColor) {
		RenderType blending = this.hidden() ? null : blending(renderType);
		if (blending == null) return;
		this.target.submitModel(model, state, poseStack, blending, lightCoords, overlayCoords, this.fade(tintedColor), uvMapping, outlineColor);
	}

	@Override
	public void submitItem(PoseStack poseStack, ItemDisplayContext displayContext, int lightCoords, int overlayCoords, int outlineColor,
			int[] tintLayers, ItemQuads quads, ItemStackRenderState.FoilType foilType) {
		this.submitQuads(poseStack, lightCoords, overlayCoords, tintLayers, quads.all());
	}

	@Override
	public void submitTextBackground(PoseStack poseStack, float x0, float y0, float x1, float y1, int color, Font.DisplayMode displayMode, int lightCoords) {
		if (!this.hidden()) this.target.submitTextBackground(poseStack, x0, y0, x1, y1, this.fade(color), displayMode, lightCoords);
	}

	@Override
	public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack poseStack, RenderType renderType, int lightCoords,
			int overlayCoords, int tintedColor, ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
		if (!this.hidden()) {
			this.target.submitCrumblingOverlay(model, state, poseStack, renderType, lightCoords, overlayCoords, tintedColor, crumblingOverlay);
		}
	}

	@Override
	public void submitBreakingBlockModel(PoseStack poseStack, List<BlockStateModelPart> parts, int progress, boolean isBlockTranslucent) {
		if (!this.hidden()) this.target.submitBreakingBlockModel(poseStack, parts, progress, isBlockTranslucent);
	}
}
