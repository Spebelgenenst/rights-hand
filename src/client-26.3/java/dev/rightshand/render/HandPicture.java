package dev.rightshand.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import org.jspecify.annotations.Nullable;

/** The picture from before the hands were drawn, for {@link PunchyLiteHands}. */
public final class HandPicture {
	/** As many as a color has. */
	private static final int STEPS = 255;
	private static final Map<PunchyLiteHands.Layer, Object> PIPELINES = new EnumMap<>(PunchyLiteHands.Layer.class);

	private static @Nullable GpuTexture picture;
	private static @Nullable GpuTextureView view;
	private static @Nullable Method attachments;
	private static @Nullable Method textureView;
	private static @Nullable Method getTexture;
	private static @Nullable Method skinView;

	private HandPicture() { }

	/** A pass that can fade what is drawn in it. */
	public interface Target {
		void rightshand$start();
	}

	static GpuTexture skin(LocalPlayer player) {
		TextureManager textures = Minecraft.getInstance().getTextureManager();
		try {
			// It returns something else since 26.4
			if (getTexture == null) getTexture = TextureManager.class.getMethod("getTexture", Identifier.class);
			Object texture = getTexture.invoke(textures, player.getSkin().body().texturePath());
			if (skinView == null) skinView = getTexture.getReturnType().getMethod(getTexture.getReturnType().isInterface() ? "textureView" : "getTextureView");
			return ((GpuTextureView) skinView.invoke(texture)).texture();
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	static @Nullable InteractionHand swingingHand(LocalPlayer player) {
		var swing = player.isSwinging() ? player.getCurrentSwing() : null;
		return swing == null ? null : swing.hand();
	}

	private static GpuTexture screen() {
		return Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
	}

	public static int height() {
		return screen().getHeight(0);
	}

	/** @return whether this will draw hands, and then everything is ready to fade them */
	public static boolean prepare(CommandEncoder encoder, RenderPassDescriptor descriptor) {
		try {
			if (!drawsOnScreen(descriptor)) return false;
			if (PunchyLiteHands.needsPicture()) take(encoder);
			return true;
		} catch (RuntimeException e) {
			PunchyLiteHands.failed(e);
			return false;
		}
	}

	private static boolean drawsOnScreen(RenderPassDescriptor descriptor) {
		try {
			if (attachments == null) {
				// Since 26.4 the depth is the last one of them
				attachments = Arrays.stream(RenderPassDescriptor.class.getMethods())
						.filter(method -> method.getName().equals("colorAttachments") || method.getName().equals("attachments")).findFirst().orElseThrow();
			}
			List<?> all = (List<?>) attachments.invoke(descriptor);
			if (all.isEmpty() || all.getFirst() == null) return false;
			if (textureView == null) textureView = all.getFirst().getClass().getMethod("textureView");
			GpuTextureView view = (GpuTextureView) textureView.invoke(all.getFirst());
			return view != null && view.texture() == screen();
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void take(CommandEncoder encoder) {
		GpuTexture screen = screen();
		int width = screen.getWidth(0);
		int height = screen.getHeight(0);
		if (picture == null || view == null || picture.getWidth(0) != width || picture.getHeight(0) != height) {
			if (view != null) view.close();
			if (picture != null) picture.close();
			picture = RenderSystem.getDevice().createTexture("Rights Hand: before the hands", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
					screen.getFormat(), width, height, 1, 1);
			view = RenderSystem.getDevice().createTextureView(picture);
		}
		encoder.copyTextureToTexture(screen, picture, 0, 0, 0, 0, 0, width, height);
	}

	/** @param strength the alpha of the picture */
	public static void draw(RenderPass pass, PunchyLiteHands.Layer layer, float strength) {
		if (view == null) return;
		try {
			Object pipeline = PIPELINES.computeIfAbsent(layer, TintPipeline::createCover);
			TintPipeline.use(pass, pipeline);
			pass.setUniform("InSampler", view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			// The shader gets the strength from the number of the corner
			pass.draw(3, 1, Math.round(strength * STEPS) * 3, 0);
		} catch (RuntimeException e) {
			PunchyLiteHands.failed(e);
		}
	}
}
