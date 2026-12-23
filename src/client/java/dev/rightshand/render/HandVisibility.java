package dev.rightshand.render;

import dev.rightshand.RightsHandClient;
import dev.rightshand.config.ModConfig;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.world.entity.HumanoidArm;

/** How visible both arms and both held items are right now, from 0 (removed) to 1 (normal). */
public record HandVisibility(float rightArm, float leftArm, float rightItem, float leftItem) {
	public static final HandVisibility NORMAL = new HandVisibility(1, 1, 1, 1);
	/** Set on the render state of the own player in third person. */
	public static final RenderStateDataKey<HandVisibility> KEY = RenderStateDataKey.create(() -> "rightshand:visibility");

	private static float fade;
	private static long lastFrame = System.nanoTime();

	public static HandVisibility firstPerson(HumanoidArm mainArm) {
		return of(RightsHandClient.config().firstPerson, mainArm);
	}

	public static HandVisibility thirdPerson(HumanoidArm mainArm) {
		return of(RightsHandClient.config().thirdPerson, mainArm);
	}

	private static HandVisibility of(ModConfig.View view, HumanoidArm mainArm) {
		float fade = RightsHandClient.fade();
		if (fade <= 0) return NORMAL;
		float hand = view.removeHand ? 1 + (view.handOpacity / 100F - 1) * fade : 1;
		float item = view.removeItem ? 1 + (view.itemOpacity / 100F - 1) * fade : 1;
		boolean right = RightsHandClient.config().hands.includes(mainArm == HumanoidArm.RIGHT);
		boolean left = RightsHandClient.config().hands.includes(mainArm == HumanoidArm.LEFT);
		return new HandVisibility(right ? hand : 1, left ? hand : 1, right ? item : 1, left ? item : 1);
	}

	public float arm(HumanoidArm arm) {
		return arm == HumanoidArm.RIGHT ? this.rightArm : this.leftArm;
	}

	public float item(HumanoidArm arm) {
		return arm == HumanoidArm.RIGHT ? this.rightItem : this.leftItem;
	}

	/** Moves towards hidden or visible and returns the progress, 0 is visible. */
	public static float fade(boolean hide, int millis) {
		long now = System.nanoTime();
		float passed = (now - lastFrame) / 1_000_000F;
		lastFrame = now;
		float step = millis <= 0 ? 1 : passed / millis;
		fade = Math.clamp(fade + (hide ? step : -step), 0F, 1F);
		return fade;
	}
}
