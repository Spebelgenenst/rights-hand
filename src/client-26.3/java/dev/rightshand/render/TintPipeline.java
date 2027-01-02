package dev.rightshand.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.rightshand.RightsHandClient;
import dev.rightshand.mixin.RenderTypeAccessor;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

/**
 * Builds the render types of the overlay. The one for faces that stay on the graphics card is the one of the game for colored boxes, only
 * with an own vertex shader. Some classes this needs were moved in 26.4, so they are looked up by name.
 */
final class TintPipeline {
	static final String NAME = "rightshand_stored_tint";
	private static final String GRID = "rightshand_grid";
	private static final String HIDDEN_GRID = "rightshand_hidden_grid";

	/** @param format how the corners are stored. @param hidden whether to draw what blocks hide instead of what they do not hide */
	private record Look(String name, Object vertexShader, Object fragmentShader, Object format, boolean cull, boolean hidden) { }

	private static Method compile;

	private TintPipeline() { }

	/** @param settings the numbers for the shader, asked once per frame */
	static RenderType create(Supplier<Matrix4f> settings) throws ReflectiveOperationException {
		// Faces away from the player cost nothing
		return create(NAME, new Look("tint", id("core/tint"), "core/position_color", format(), true, false), settings);
	}

	/** @param hidden whether to draw what blocks hide instead of what they do not hide */
	static RenderType createGrid(Supplier<Matrix4f> settings, boolean hidden) throws ReflectiveOperationException {
		Object format = com.mojang.blaze3d.vertex.DefaultVertexFormat.class.getField("ENTITY").get(null);
		return create(hidden ? HIDDEN_GRID : GRID, new Look(hidden ? "hidden_grid" : "grid", id("core/grid"), id("core/grid"), format, false, hidden), settings);
	}

	static boolean isGrid(String name) {
		return name.equals(GRID) || name.equals(HIDDEN_GRID);
	}

	private static RenderType create(String name, Look look, Supplier<Matrix4f> settings) throws ReflectiveOperationException {
		Object plain = pipeline(look, null);
		Map<OitStage, Object> stages = new EnumMap<>(OitStage.class);
		for (OitStage stage : OitStage.values()) stages.put(stage, pipeline(look, stage));

		RenderSetup.RenderSetupBuilder builder;
		Method builderMethod = method(RenderSetup.class, "builder", 1);
		if (builderMethod.getParameterTypes()[0] == Function.class) {
			Function<OitStage, Object> provider = stage -> stage == null ? plain : stages.get(stage);
			builder = (RenderSetup.RenderSetupBuilder) builderMethod.invoke(null, provider);
		} else {
			builder = (RenderSetup.RenderSetupBuilder) builderMethod.invoke(null, plain);
			Object set = Class.forName("net.minecraft.client.renderer.oit.OitPipelineSet").getDeclaredConstructors()[0]
					.newInstance(stages.get(OitStage.DEPTH_BOUNDS), stages.get(OitStage.TRANSMITTANCE), stages.get(OitStage.ACCUMULATE));
			method(builder.getClass(), "setOitPipelines", 1).invoke(builder, set);
		}
		return RenderTypeAccessor.rightshand$create(name, builder
				.setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
				.setTextureTransform(new TextureTransform(name + "_settings", settings))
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
	static Object createCover(PunchyLiteHands.Layer layer) {
		try {
			Class<?> pipelineClass = find("com.mojang.blaze3d.pipeline.RenderPipeline", "com.mojang.renderpearl.api.pipeline.RenderPipeline");
			Class<?> snippetClass = Class.forName(pipelineClass.getName() + "$Snippet");
			Object builder = method(pipelineClass, "builder", 1).invoke(null, Array.newInstance(snippetClass, 0));
			Class<?> type = builder.getClass();
			type.getMethod("withLocation", Identifier.class).invoke(builder, id("pipeline/" + layer.name().toLowerCase(Locale.ROOT)));
			type.getMethod("withVertexShader", Identifier.class).invoke(builder, id("core/cover"));
			type.getMethod("withFragmentShader", Identifier.class).invoke(builder, id("core/cover"));
			type.getMethod("withBindGroupLayout", BindGroupLayout.class).invoke(builder, BindGroupLayouts.IN_SAMPLER);
			type.getMethod("withPrimitiveTopology", PrimitiveTopology.class).invoke(builder, PrimitiveTopology.TRIANGLES);
			type.getMethod("withColorTargetState", ColorTargetState.class).invoke(builder, new ColorTargetState(blending(layer)));
			return type.getMethod("build").invoke(builder);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Sets a pipeline. Since 26.4 it also has to fit to the pass. */
	static void use(RenderPass pass, Object pipeline) {
		try {
			if (compile == null) {
				for (Method method : RenderSystem.class.getMethods()) {
					if (method.getName().equals("getCompiledPipeline")) compile = method;
				}
			}
			Object compiled = compile.getParameterCount() == 1 ? compile.invoke(null, pipeline)
					: compile.invoke(null, pipeline, method(RenderPass.class, "activeSubpass", 0).invoke(pass));
			pass.setPipeline((CompiledRenderPipeline) compiled);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Lines that do not hide what is behind them. */
	static RenderType lines() {
		return RenderTypes.linesTranslucentNoDepthWrite();
	}

	/** @param stage the pass of "Improved Transparency", or null without it */
	private static Object pipeline(Look look, OitStage stage) throws ReflectiveOperationException {
		Class<?> pipelineClass = find("com.mojang.blaze3d.pipeline.RenderPipeline", "com.mojang.renderpearl.api.pipeline.RenderPipeline");
		Class<?> snippetClass = Class.forName(pipelineClass.getName() + "$Snippet");
		Object builder = method(pipelineClass, "builder", 1).invoke(null, Array.newInstance(snippetClass, 0));
		Class<?> type = builder.getClass();

		Method withLayout = type.getMethod("withBindGroupLayout", BindGroupLayout.class);
		withLayout.invoke(builder, BindGroupLayouts.GLOBALS);
		withLayout.invoke(builder, BindGroupLayouts.PROJECTION);
		withLayout.invoke(builder, BindGroupLayouts.DYNAMIC_TRANSFORMS);
		type.getMethod("withVertexShader", look.vertexShader.getClass()).invoke(builder, look.vertexShader);
		type.getMethod("withFragmentShader", look.fragmentShader.getClass()).invoke(builder, look.fragmentShader);
		method(type, "withVertexBinding", 2).invoke(builder, 0, look.format);
		type.getMethod("withPrimitiveTopology", PrimitiveTopology.class).invoke(builder, PrimitiveTopology.QUADS);
		type.getMethod("withCull", boolean.class).invoke(builder, look.cull);
		if (stage == null) {
			type.getMethod("withColorTargetState", ColorTargetState.class).invoke(builder, new ColorTargetState(BlendFunction.TRANSLUCENT));
		} else {
			Class<?> pipelines = find("net.minecraft.client.renderer.pipeline.RenderPipelines", "net.minecraft.client.renderer.RenderPipelines");
			type.getMethod("withSnippet", snippetClass).invoke(builder, pipelines.getField("OIT_" + stage.name() + "_SNIPPET").get(null));
		}
		CompareOp depth = look.hidden ? CompareOp.LESS_THAN : CompareOp.GREATER_THAN_OR_EQUAL;
		type.getMethod("withDepthStencilState", DepthStencilState.class).invoke(builder, new DepthStencilState(depth, false));
		String name = "pipeline/" + look.name + (stage == null ? "" : "_" + stage.name().toLowerCase(java.util.Locale.ROOT));
		type.getMethod("withLocation", Identifier.class).invoke(builder, id(name));
		return type.getMethod("build").invoke(builder);
	}

	/** One {@link Corner}. */
	private static Object format() throws ReflectiveOperationException {
		Class<?> formatClass = find("com.mojang.blaze3d.vertex.VertexFormat", "com.mojang.renderpearl.api.vertex.VertexFormat");
		Object builder = formatClass.getMethod("builder", int.class).invoke(null, 0);
		builder.getClass().getMethod("addAttribute", String.class, GpuFormat.class).invoke(builder, "Corner", GpuFormat.RG32_UINT);
		return builder.getClass().getMethod("build").invoke(builder);
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(RightsHandClient.ID, path);
	}

	private static Class<?> find(String name, String otherName) throws ClassNotFoundException {
		try {
			return Class.forName(name);
		} catch (ClassNotFoundException e) {
			return Class.forName(otherName);
		}
	}

	private static Method method(Class<?> type, String name, int parameters) throws NoSuchMethodException {
		for (Method method : type.getMethods()) {
			if (method.getName().equals(name) && method.getParameterCount() == parameters) return method;
		}
		throw new NoSuchMethodException(type.getName() + "." + name);
	}
}
