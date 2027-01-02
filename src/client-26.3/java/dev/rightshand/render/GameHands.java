package dev.rightshand.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;

/** The hands in first person as the game itself draws them, without what other mods change about it. */
public interface GameHands {
	void rightshand$submit(float partialTicks, PoseStack poseStack, SubmitNodeCollector collector, PlayerRenderState player,
			FirstPersonHandsAndItemsRenderState hands);
}
