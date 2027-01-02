package dev.rightshand.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;

/** The hands in first person as the game itself draws them, without what other mods change about it. */
public interface GameHands {
	void rightshand$submit(float partialTicks, PoseStack poseStack, SubmitNodeCollector collector, LocalPlayer player, int lightCoords);
}
