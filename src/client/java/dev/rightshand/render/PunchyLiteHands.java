package dev.rightshand.render;

import dev.rightshand.RightsHandClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.jspecify.annotations.Nullable;

/**
 * Hands and items in first person if Punchy! Lite is installed. It draws them on its own, has no documented API and its license forbids
 * looking into it. So this only uses what the game offers: while it draws the hands, the picture from before is laid over them again, as
 * much as they have to disappear. Arms are told from items by the texture, and the right from the left hand by the side of the screen.
 */
public final class PunchyLiteHands {
	/** With both installed only the full Punchy is active. */
	private static final boolean ACTIVE = FabricLoader.getInstance().isModLoaded("punchy_lite")
			&& !FabricLoader.getInstance().isModLoaded("punchy");
	/** How far the border between both hands is from the middle, as a part of the height. A third of the width on a 16:9 screen. */
	private static final float BORDER = 16 / 9F / 6;
	/** The same while the main hand hits, so none of the hand that has to disappear is left: where the sword ends or where the arm ends. */
	private static final float SWORD_BORDER = 16 / 9F * 0.26F;
	private static final float ARM_BORDER = 16 / 9F * 0.2F;
	/** Ticks. The hands of Punchy! Lite need longer than the ones of the game to come back. */
	private static final int SWING_TIME = 20;

	/** Only set while the game draws the hands and something has to be hidden. */
	private static @Nullable HandVisibility visibility;
	private static @Nullable Object skin;
	private static int width;
	private static boolean broken;
	private static @Nullable InteractionHand lastSwing;
	private static int lastSwingTick;
	private static int border;

	private PunchyLiteHands() { }

	public static void begin() {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		if (!ACTIVE || broken || player == null) return;
		try {
			begin(minecraft, player);
		} catch (RuntimeException e) {
			failed(e);
		}
	}

	private static void begin(Minecraft minecraft, LocalPlayer player) {
		HumanoidArm mainArm = player.getMainArm();
		HandVisibility now = HandVisibility.firstPerson(mainArm);
		if (now.equals(HandVisibility.NORMAL)) return;
		InteractionHand swinging = swingingHand(player);
		// The main hand may swing through the whole picture if the other one is empty
		if (swinging == InteractionHand.MAIN_HAND && player.getOffhandItem().isEmpty() && !now.hides(mainArm)) return;

		visibility = now;
		skin = HandPicture.skin(player);
		var screen = minecraft.gameRenderer.mainRenderTarget().getColorTexture();
		width = screen.getWidth(0);
		boolean offHand = (player.isUsingItem() ? player.getUsedItemHand() : swinging) == InteractionHand.OFF_HAND;
		// The hand that does something gets more space, also beyond the middle
		float fromMiddle = offHand || swinging == null ? BORDER : player.getOffhandItem().isEmpty() ? width
				: now.hidesMore(mainArm) ? SWORD_BORDER : ARM_BORDER;
		boolean toTheLeft = (mainArm == HumanoidArm.RIGHT) != offHand;
		border = Math.clamp(Math.round(width / 2F + (toTheLeft ? -fromMiddle : fromMiddle) * screen.getHeight(0)), 0, width);
	}

	private static @Nullable InteractionHand swingingHand(LocalPlayer player) {
		InteractionHand now = HandPicture.swingingHand(player);
		if (now != null) {
			lastSwing = now;
			lastSwingTick = player.tickCount;
		} else if (player.tickCount < lastSwingTick || player.tickCount > lastSwingTick + SWING_TIME) {
			lastSwing = null;
		}
		return lastSwing;
	}

	public static void end() {
		visibility = null;
		skin = null;
	}

	/** Rather shows the hands than crashes the game. */
	public static void failed(RuntimeException e) {
		RightsHandClient.LOGGER.error("Could not fade the hands of Punchy! Lite, they stay visible until the next start", e);
		broken = true;
		end();
	}

	/** @return whether the hands are faded here, so nothing else may fade them */
	public static boolean fading() {
		return visibility != null;
	}

	/** @return whether something is only faded and not removed, which needs the picture from before */
	public static boolean needsPicture() {
		return visibility != null && (partly(visibility.rightArm()) || partly(visibility.leftArm()) || partly(visibility.rightItem())
				|| partly(visibility.leftItem()));
	}

	private static boolean partly(float alpha) {
		return alpha > 0 && alpha < 1;
	}

	/** What can be drawn to fade something. All of them only use the picture from before and its strength. */
	public enum Layer {
		/** Covers everything. */
		COVER,
		/** Multiplies the mask, which is the alpha of the screen, with the strength. Whatever is drawn afterwards adds itself to the mask. */
		MASK,
		/** Covers as much as the mask says and removes it. */
		COVER_MASKED
	}

	/** What can be done while something is drawn. */
	public interface Canvas {
		/** Draws only in this part of the screen from now on. */
		void rightshand$limit(int x, int width);

		void rightshand$unlimit();

		void rightshand$cover(Layer layer, float strength, int x, int width);
	}

	/** One pass in which hands or items are drawn. */
	public static final class Pass {
		private final HandVisibility visible = visibility;
		private final Side left;
		private final Side right;
		private final Canvas canvas;
		private boolean arm;
		private boolean limited;

		public Pass(Canvas canvas) {
			this.canvas = canvas;
			this.left = new Side(canvas, 0, border);
			this.right = new Side(canvas, border, width - border);
		}

		/** Skin and armor belong to the arm, everything else to the item. */
		public void texture(String name, Object texture, String label) {
			// These are the light and the red of hurt players
			if (name.equals("Sampler1") || name.equals("Sampler2")) return;
			this.arm = texture == skin || label.contains("textures/entity/equipment/") || label.contains("textures/trims/");
		}

		/** @return whether to draw at all */
		public boolean beforeDraw() {
			float left = this.arm ? this.visible.leftArm() : this.visible.leftItem();
			float right = this.arm ? this.visible.rightArm() : this.visible.rightItem();
			if (left <= 0 && right <= 0) return false;
			this.left.next(left);
			this.right.next(right);
			this.limited = left <= 0 || right <= 0;
			if (this.limited) {
				Side side = left <= 0 ? this.right : this.left;
				this.canvas.rightshand$limit(side.x, side.width);
			}
			return true;
		}

		public void afterDraw() {
			if (this.limited) this.canvas.rightshand$unlimit();
			this.limited = false;
		}

		public void finish() {
			this.left.finish();
			this.right.finish();
		}
	}

	/** The part of the screen in which one of the hands is. */
	private static final class Side {
		private final Canvas canvas;
		private final int x;
		private final int width;
		/** Of what was drawn last and is not covered yet. */
		private float alpha = Float.NaN;
		/** Whether only that has to be covered, and not what was drawn before. */
		private boolean masked;

		private Side(Canvas canvas, int x, int width) {
			this.canvas = canvas;
			this.x = x;
			this.width = width;
		}

		/** Has to be called before something is drawn. */
		private void next(float alpha) {
			if (alpha <= 0 || alpha == this.alpha) return;
			if (!this.masked && this.alpha < alpha) {
				// Will be covered together with the next one, so it only has to lose the difference now
				this.cover(Layer.COVER, 1 - this.alpha / alpha);
			} else if (this.masked || this.alpha > alpha) {
				this.finish();
				this.masked = alpha < 1;
				if (this.masked) this.cover(Layer.MASK, 0);
			}
			this.alpha = alpha;
		}

		private void finish() {
			if (this.masked) {
				this.cover(Layer.MASK, 1 - this.alpha);
				this.cover(Layer.COVER_MASKED, 1);
			} else if (this.alpha < 1) {
				this.cover(Layer.COVER, 1 - this.alpha);
			}
		}

		private void cover(Layer layer, float strength) {
			if (this.width > 0) this.canvas.rightshand$cover(layer, strength, this.x, this.width);
		}
	}
}
