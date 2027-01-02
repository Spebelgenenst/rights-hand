package dev.rightshand.render;

import dev.rightshand.RightsHandClient;
import dev.rightshand.config.ModConfig;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.world.entity.HumanoidArm;

/** How visible both arms and both held items are right now, from 0 (removed) to 1 (normal). */
public record HandVisibility(float rightArm, float leftArm, float rightItem, float leftItem) {
	public static final HandVisibility NORMAL = new HandVisibility(1, 1, 1, 1);
	/** Set on the render state of players in third person. */
	public static final RenderStateDataKey<HandVisibility> KEY = RenderStateDataKey.create(() -> "rightshand:visibility");

	public static HandVisibility firstPerson(HumanoidArm mainArm) {
		return of(RightsHandClient.config().firstPerson, mainArm, RightsHandClient.fade());
	}

	public static HandVisibility thirdPerson(HumanoidArm mainArm) {
		return thirdPerson(mainArm, RightsHandClient.fade());
	}

	/** @param fade the progress of a {@link Fade} */
	public static HandVisibility thirdPerson(HumanoidArm mainArm, float fade) {
		return of(RightsHandClient.config().thirdPerson, mainArm, fade);
	}

	private static HandVisibility of(ModConfig.View view, HumanoidArm mainArm, float fade) {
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

	public boolean hides(HumanoidArm arm) {
		return this.arm(arm) < 1 || this.item(arm) < 1;
	}

	/** @return whether this hand disappears more than the other one */
	public boolean hidesMore(HumanoidArm arm) {
		return this.arm(arm) + this.item(arm) < this.arm(arm.getOpposite()) + this.item(arm.getOpposite());
	}

	/** How far the hands of one player have disappeared. */
	public static final class Fade {
		private float progress;
		private long lastFrame;

		/** Moves towards hidden or visible and returns the progress, 0 is visible. After a long break it is there at once. */
		public float move(boolean hide, int millis) {
			long now = System.nanoTime();
			float passed = (now - this.lastFrame) / 1_000_000F;
			boolean first = this.lastFrame == 0;
			this.lastFrame = now;
			float step = millis <= 0 || first ? 1 : passed / millis;
			this.progress = Math.clamp(this.progress + (hide ? step : -step), 0F, 1F);
			return this.progress;
		}
	}
}
