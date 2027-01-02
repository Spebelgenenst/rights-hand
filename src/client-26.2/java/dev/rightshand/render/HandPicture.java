package dev.rightshand.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderPassDescriptor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import org.jspecify.annotations.Nullable;

/** The picture from before the hands were drawn, for {@link PunchyLiteHands}. */
public final class HandPicture {
	/** As many as a color has. */
	private static final int STEPS = 255;
	private static final Map<PunchyLiteHands.Layer, RenderPipeline> PIPELINES = new EnumMap<>(PunchyLiteHands.Layer.class);

	private static @Nullable GpuTexture picture;
	private static @Nullable GpuTextureView view;

	private HandPicture() { }

	/** A pass that can fade what is drawn in it. */
	public interface Target {
		void rightshand$start();
	}

	static GpuTexture skin(LocalPlayer player) {
		return Minecraft.getInstance().getTextureManager().getTexture(player.getSkin().body().texturePath()).getTexture();
	}

	static @Nullable InteractionHand swingingHand(LocalPlayer player) {
		if (!player.swinging) return null;
		return player.swingingArm == InteractionHand.OFF_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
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
		var attachment = descriptor.colorAttachments().isEmpty() ? null : descriptor.colorAttachments().getFirst();
		return attachment != null && attachment.textureView() != null && attachment.textureView().texture() == screen();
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
			RenderPipeline pipeline = PIPELINES.computeIfAbsent(layer, TintPipeline::createCover);
			pass.setPipeline(pipeline);
			pass.bindTexture("InSampler", view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			// The shader gets the strength from the number of the corner
			pass.draw(3, 1, Math.round(strength * STEPS) * 3, 0);
		} catch (RuntimeException e) {
			PunchyLiteHands.failed(e);
		}
	}
}
