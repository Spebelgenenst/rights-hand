package dev.rightshand.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.rightshand.mixin.RenderSetupAccessor;
import dev.rightshand.mixin.RenderTypeAccessor;
import dev.rightshand.mixin.TextureBindingAccessor;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

/**
 * What {@link FadingCollector} does the same way in every Minecraft version.
 *
 * <p>Passes everything on to the real collector, but with less opacity. Most items are drawn with render
 * types that cannot blend, these are swapped for the translucent one with the same texture.
 */
abstract class FadingBase implements OrderedSubmitNodeCollector {
	private static final String MAIN_TEXTURE = "Sampler0";

	protected final OrderedSubmitNodeCollector target;
	protected final float alpha;

	protected FadingBase(OrderedSubmitNodeCollector target, float alpha) {
		this.target = target;
		this.alpha = alpha;
	}

	protected boolean hidden() {
		return this.alpha <= 0;
	}

	protected abstract VertexConsumer fading(VertexConsumer buffer);

	protected int fade(int color) {
		return ARGB.multiplyAlpha(color, this.alpha);
	}

	private static @Nullable Identifier texture(RenderType type) {
		Object binding = ((RenderSetupAccessor) (Object) ((RenderTypeAccessor) type).rightshand$state()).rightshand$textures().get(MAIN_TEXTURE);
		return binding == null ? null : ((TextureBindingAccessor) binding).rightshand$location();
	}

	/** @return the render type to use instead so that it can blend, or null to draw nothing */
	protected static @Nullable RenderType blending(RenderType type) {
		Identifier texture = texture(type);
		if (type.hasBlending()) {
			// A glint layer on its own ignores opacity and would stay at full strength
			boolean glint = ItemFeatureRenderer.ENCHANTED_GLINT_ITEM.equals(texture) || ItemFeatureRenderer.ENCHANTED_GLINT_ARMOR.equals(texture);
			return glint ? null : type;
		}
		return texture == null ? type : RenderTypes.entityTranslucent(texture);
	}

	protected void submitQuads(PoseStack poseStack, int lightCoords, int overlayCoords, int[] tintLayers, List<BakedQuad> quads) {
		if (this.hidden() || quads.isEmpty()) return;
		// All quads of an item normally share one texture atlas
		Identifier atlas = quads.getFirst().materialInfo().sprite().atlasLocation();
		this.target.submitCustomGeometry(poseStack, RenderTypes.itemTranslucent(atlas), (pose, buffer) -> {
			QuadInstance instance = new QuadInstance();
			instance.setLightCoords(lightCoords);
			instance.setOverlayCoords(overlayCoords);
			for (BakedQuad quad : quads) {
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
		this.target.submitCustomGeometry(poseStack, renderType, (pose, buffer) -> renderer.render(pose, this.fading(buffer)));
	}

	@Override
	public void submitText(PoseStack poseStack, float x, float y, FormattedCharSequence string, boolean dropShadow, Font.DisplayMode displayMode,
			int lightCoords, int color, int backgroundColor, int outlineColor) {
		if (this.hidden()) return;
		this.target.submitText(poseStack, x, y, string, dropShadow, displayMode, lightCoords, this.fade(color), this.fade(backgroundColor), outlineColor);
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
	public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState movingBlock, int outlineColor) {
		if (!this.hidden()) this.target.submitMovingBlock(poseStack, movingBlock, outlineColor);
	}

	@Override
	public void submitBlockModel(PoseStack poseStack, RenderType renderType, List<BlockStateModelPart> parts, int[] tintLayers, int lightCoords,
			int overlayCoords, int outlineColor) {
		if (!this.hidden()) this.target.submitBlockModel(poseStack, renderType, parts, tintLayers, lightCoords, overlayCoords, outlineColor);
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
	protected abstract class FadingVertices implements VertexConsumer {
		protected final VertexConsumer buffer;

		protected FadingVertices(VertexConsumer buffer) {
			this.buffer = buffer;
		}

		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			this.buffer.addVertex(x, y, z);
			return this;
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			this.buffer.setColor(r, g, b, Math.round(a * FadingBase.this.alpha));
			return this;
		}

		@Override
		public VertexConsumer setColor(int color) {
			this.buffer.setColor(FadingBase.this.fade(color));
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
