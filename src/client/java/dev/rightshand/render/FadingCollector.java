package dev.rightshand.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.rightshand.mixin.RenderSetupAccessor;
import dev.rightshand.mixin.RenderTypeAccessor;
import dev.rightshand.mixin.TextureBindingAccessor;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

/**
 * Passes everything on to the real collector, but with less opacity. Most items are drawn with render
 * types that cannot blend, these are swapped for the translucent one with the same texture.
 */
public class FadingCollector implements OrderedSubmitNodeCollector {
	private static final String MAIN_TEXTURE = "Sampler0";

	private final OrderedSubmitNodeCollector target;
	protected final float alpha;

	private FadingCollector(OrderedSubmitNodeCollector target, float alpha) {
		this.target = target;
		this.alpha = alpha;
	}

	/** @return the collector itself for full opacity, otherwise one that fades or drops what it gets */
	public static SubmitNodeCollector of(SubmitNodeCollector target, float alpha) {
		return alpha >= 1 ? target : new Root(target, alpha);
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

	private boolean hidden() {
		return this.alpha <= 0;
	}

	private int fade(int color) {
		return ARGB.multiplyAlpha(color, this.alpha);
	}

	private static @Nullable Identifier texture(RenderType type) {
		Object binding = ((RenderSetupAccessor) (Object) ((RenderTypeAccessor) type).rightshand$state()).rightshand$textures().get(MAIN_TEXTURE);
		return binding == null ? null : ((TextureBindingAccessor) binding).rightshand$location();
	}

	@Override
	public <S> void submitModel(Model<? super S> model, S state, PoseStack poseStack, RenderType renderType, int lightCoords,
			int overlayCoords, int tintedColor, @Nullable UvMapping uvMapping, int outlineColor) {
		if (this.hidden()) return;
		Identifier texture = texture(renderType);
		if (renderType.hasBlending()) {
			// A glint layer on its own ignores opacity and would stay at full strength
			if (ItemFeatureRenderer.ENCHANTED_GLINT_ITEM.equals(texture) || ItemFeatureRenderer.ENCHANTED_GLINT_ARMOR.equals(texture)) return;
		} else if (texture != null) {
			renderType = RenderTypes.entityTranslucent(texture);
		}
		this.target.submitModel(model, state, poseStack, renderType, lightCoords, overlayCoords, this.fade(tintedColor), uvMapping, outlineColor);
	}

	@Override
	public void submitItem(PoseStack poseStack, ItemDisplayContext displayContext, int lightCoords, int overlayCoords, int outlineColor,
			int[] tintLayers, ItemQuads quads, ItemStackRenderState.FoilType foilType) {
		if (this.hidden() || quads.isEmpty()) return;
		// All quads of an item normally share one texture atlas
		Identifier atlas = quads.all().getFirst().materialInfo().sprite().atlasLocation();
		this.target.submitCustomGeometry(poseStack, RenderTypes.itemTranslucent(atlas), (pose, buffer) -> {
			QuadInstance instance = new QuadInstance();
			instance.setLightCoords(lightCoords);
			instance.setOverlayCoords(overlayCoords);
			for (BakedQuad quad : quads.all()) {
				BakedQuad.MaterialInfo material = quad.materialInfo();
				if (!material.sprite().atlasLocation().equals(atlas)) continue;
				int layer = material.tintIndex();
				boolean tinted = material.isTinted() && layer >= 0 && layer < tintLayers.length;
				instance.setColor(this.fade(tinted ? tintLayers[layer] : -1));
				buffer.putBakedQuad(pose, quad, instance);
			}
		});
	}

	@Override
	public void submitCustomGeometry(PoseStack poseStack, RenderType renderType, SubmitNodeCollector.CustomGeometryRenderer renderer) {
		if (this.hidden()) return;
		this.target.submitCustomGeometry(poseStack, renderType, (pose, buffer) -> renderer.render(pose, new FadingVertices(buffer)));
	}

	@Override
	public void submitText(PoseStack poseStack, float x, float y, FormattedCharSequence string, boolean dropShadow, Font.DisplayMode displayMode,
			int lightCoords, int color, int backgroundColor, int outlineColor) {
		if (this.hidden()) return;
		this.target.submitText(poseStack, x, y, string, dropShadow, displayMode, lightCoords, this.fade(color), this.fade(backgroundColor), outlineColor);
	}

	@Override
	public void submitTextBackground(PoseStack poseStack, float x0, float y0, float x1, float y1, int color, Font.DisplayMode displayMode, int lightCoords) {
		if (!this.hidden()) this.target.submitTextBackground(poseStack, x0, y0, x1, y1, this.fade(color), displayMode, lightCoords);
	}

	// The rest is not used by hands and items. It is passed on unchanged unless everything is hidden.

	@Override
	public void submitShadow(PoseStack poseStack, float radius, List<EntityRenderState.ShadowPiece> pieces) {
		if (!this.hidden()) this.target.submitShadow(poseStack, radius, pieces);
	}

	@Override
	public void submitNameTag(PoseStack poseStack, @Nullable Vec3 attachment, int offset, Component name, boolean seeThrough, int lightCoords,
			CameraRenderState camera) {
		if (!this.hidden()) this.target.submitNameTag(poseStack, attachment, offset, name, seeThrough, lightCoords, camera);
	}

	@Override
	public void submitFlame(PoseStack poseStack, EntityRenderState renderState, Quaternionf rotation) {
		if (!this.hidden()) this.target.submitFlame(poseStack, renderState, rotation);
	}

	@Override
	public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState leashState) {
		if (!this.hidden()) this.target.submitLeash(poseStack, leashState);
	}

	@Override
	public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack poseStack, RenderType renderType, int lightCoords,
			int overlayCoords, int tintedColor, ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
		if (!this.hidden()) {
			this.target.submitCrumblingOverlay(model, state, poseStack, renderType, lightCoords, overlayCoords, tintedColor, crumblingOverlay);
		}
	}

	@Override
	public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState movingBlock, int outlineColor) {
		if (!this.hidden()) this.target.submitMovingBlock(poseStack, movingBlock, outlineColor);
	}

	@Override
	public void submitBlockModel(PoseStack poseStack, RenderType renderType, List<BlockStateModelPart> parts, int[] tintLayers, int lightCoords,
			int overlayCoords, int outlineColor) {
		if (!this.hidden()) this.target.submitBlockModel(poseStack, renderType, parts, tintLayers, lightCoords, overlayCoords, outlineColor);
	}

	@Override
	public void submitBreakingBlockModel(PoseStack poseStack, List<BlockStateModelPart> parts, int progress, boolean isBlockTranslucent) {
		if (!this.hidden()) this.target.submitBreakingBlockModel(poseStack, parts, progress, isBlockTranslucent);
	}

	@Override
	public void submitShapeOutline(PoseStack poseStack, VoxelShape shape, RenderType renderType, int color, float width, boolean afterTerrain) {
		if (!this.hidden()) this.target.submitShapeOutline(poseStack, shape, renderType, color, width, afterTerrain);
	}

	@Override
	public void submitQuadParticleGroup(QuadParticleRenderState particles) {
		if (!this.hidden()) this.target.submitQuadParticleGroup(particles);
	}

	@Override
	public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState camera, boolean onTop) {
		if (!this.hidden()) this.target.submitGizmoPrimitives(group, camera, onTop);
	}

	/** Scales the alpha of every vertex color. */
	private final class FadingVertices implements VertexConsumer {
		private final VertexConsumer buffer;

		private FadingVertices(VertexConsumer buffer) {
			this.buffer = buffer;
		}

		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			this.buffer.addVertex(x, y, z);
			return this;
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			this.buffer.setColor(r, g, b, Math.round(a * FadingCollector.this.alpha));
			return this;
		}

		@Override
		public VertexConsumer setColor(int color) {
			this.buffer.setColor(FadingCollector.this.fade(color));
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			this.buffer.setUv(u, v);
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			this.buffer.setUv1(u, v);
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			this.buffer.setUv2(u, v);
			return this;
		}

		@Override
		public VertexConsumer setUv3(float u, float v) {
			this.buffer.setUv3(u, v);
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			this.buffer.setNormal(x, y, z);
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			this.buffer.setLineWidth(width);
			return this;
		}
	}
}
