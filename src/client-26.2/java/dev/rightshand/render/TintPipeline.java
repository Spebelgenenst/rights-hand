package dev.rightshand.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.BlendFactor;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.rightshand.RightsHandClient;
import dev.rightshand.mixin.RenderTypeAccessor;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

/**
 * Builds the render types of the overlay. The one for faces that stay on the graphics card is the one of the game for colored boxes, only
 * with an own vertex shader.
 */
final class TintPipeline {
	private static final Identifier LOCATION = Identifier.fromNamespaceAndPath(RightsHandClient.ID, "pipeline/tint");
	static final String NAME = LOCATION.toString();
	private static final Identifier GRID = Identifier.fromNamespaceAndPath(RightsHandClient.ID, "pipeline/grid");
	private static final Identifier HIDDEN_GRID = Identifier.fromNamespaceAndPath(RightsHandClient.ID, "pipeline/hidden_grid");

	private TintPipeline() { }

	/** @param settings the numbers for the shader, asked once per frame */
	static RenderType create(Supplier<Matrix4f> settings) throws ReflectiveOperationException {
		RenderPipeline pipeline = RenderPipeline.builder()
				.withLocation(LOCATION)
				.withBindGroupLayout(BindGroupLayouts.GLOBALS)
				.withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
				.withVertexShader(Identifier.fromNamespaceAndPath(RightsHandClient.ID, "core/tint"))
				.withFragmentShader("core/position_color")
				// One Corner
				.withVertexBinding(0, VertexFormat.builder(0).addAttribute("Corner", GpuFormat.RG32_UINT).build())
				.withPrimitiveTopology(PrimitiveTopology.QUADS)
				// Faces away from the player cost nothing
				.withCull(true)
				.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
				.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
				.build();
		return RenderTypeAccessor.rightshand$create("rightshand_stored_tint", RenderSetup.builder(pipeline)
				.setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
				.setTextureTransform(new TextureTransform("rightshand_settings", settings))
				.createRenderSetup());
	}

	/** @param hidden whether to draw what blocks hide instead of what they do not hide */
	static RenderType createGrid(Supplier<Matrix4f> settings, boolean hidden) throws ReflectiveOperationException {
		RenderPipeline pipeline = RenderPipeline.builder()
				.withLocation(hidden ? HIDDEN_GRID : GRID)
				.withBindGroupLayout(BindGroupLayouts.GLOBALS)
				.withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
				.withVertexShader(Identifier.fromNamespaceAndPath(RightsHandClient.ID, "core/grid"))
				.withFragmentShader(Identifier.fromNamespaceAndPath(RightsHandClient.ID, "core/grid"))
				.withVertexBinding(0, DefaultVertexFormat.ENTITY)
				.withPrimitiveTopology(PrimitiveTopology.QUADS)
				.withCull(false)
				.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
				.withDepthStencilState(new DepthStencilState(hidden ? CompareOp.LESS_THAN : CompareOp.GREATER_THAN_OR_EQUAL, false))
				.build();
		return RenderTypeAccessor.rightshand$create(hidden ? "rightshand_hidden_grid" : "rightshand_grid", RenderSetup.builder(pipeline)
				.setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
				.setTextureTransform(new TextureTransform("rightshand_grid_settings", settings))
				.createRenderSetup());
	}

	private static BlendFunction blending(PunchyLiteHands.Layer layer) {
		return switch (layer) {
			case COVER -> BlendFunction.TRANSLUCENT;
			// Only changes the alpha of the screen, which nothing else needs
			case MASK -> new BlendFunction(BlendFactor.ZERO, BlendFactor.ONE, BlendFactor.ZERO, BlendFactor.SRC_ALPHA);
			case COVER_MASKED -> new BlendFunction(BlendFactor.DST_ALPHA, BlendFactor.ONE_MINUS_DST_ALPHA, BlendFactor.ONE, BlendFactor.ZERO);
		};
	}

	/** Lays a picture over the whole screen. */
	static RenderPipeline createCover(PunchyLiteHands.Layer layer) {
		return RenderPipeline.builder()
				.withLocation(Identifier.fromNamespaceAndPath(RightsHandClient.ID, "pipeline/" + layer.name().toLowerCase(Locale.ROOT)))
				.withVertexShader(Identifier.fromNamespaceAndPath(RightsHandClient.ID, "core/cover"))
				.withFragmentShader(Identifier.fromNamespaceAndPath(RightsHandClient.ID, "core/cover"))
				.withShaderDefine("CORNER_IS_ID")
				.withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
				.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
				.withColorTargetState(new ColorTargetState(blending(layer)))
				.build();
	}

	static boolean isGrid(String name) {
		return name.equals(GRID.toString()) || name.equals(HIDDEN_GRID.toString());
	}

	/** Lines that do not hide what is behind them. */
	static RenderType lines() {
		return RenderTypes.linesTranslucent();
	}
}
