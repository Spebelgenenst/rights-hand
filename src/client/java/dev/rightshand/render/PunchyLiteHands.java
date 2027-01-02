package dev.rightshand.render;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.HumanoidArm;

/**
 * Hands and items in first person if Punchy! Lite is installed. It draws them on its own, has no documented API and its license forbids
 * looking into it. So while something has to be hidden, the game draws its own hands instead.
 */
public final class PunchyLiteHands {
	/** With both installed only the full Punchy is active. */
	private static final boolean ACTIVE = FabricLoader.getInstance().isModLoaded("punchy_lite")
			&& !FabricLoader.getInstance().isModLoaded("punchy");

	private PunchyLiteHands() { }

	/** @return whether the game should draw the hands in this frame */
	public static boolean replaced() {
		LocalPlayer player = Minecraft.getInstance().player;
		if (!ACTIVE || player == null) return false;
		HandVisibility visibility = HandVisibility.firstPerson(player.getMainArm());
		if (hides(visibility, player.getMainArm())) return true;
		// Without an item the off hand only shows up at a large map
		return hides(visibility, player.getMainArm().getOpposite())
				&& (!player.getOffhandItem().isEmpty() || player.getMainHandItem().has(DataComponents.MAP_ID));
	}

	private static boolean hides(HandVisibility visibility, HumanoidArm arm) {
		return visibility.arm(arm) < 1 || visibility.item(arm) < 1;
	}
}
