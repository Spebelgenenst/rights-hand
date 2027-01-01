package dev.rightshand.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.rightshand.RightsHandClient;
import dev.rightshand.mixin.ItemStackRenderStateAccessor;
import dev.rightshand.mixin.LayerRenderStateAccessor;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import punchy.api.PunchyApi;

/**
 * Hands and items in first person if Punchy is installed, because it draws them on its own. Only its public API is used, which is
 * the same for all Minecraft versions: https://wiki.punchymod.com/punchy/api
 */
public final class PunchyHands {
	private static final int NEEDED = 3;
	/** What would stay visible on an arm that is only faded. */
	private static final int ON_THE_ARM = PunchyApi.LAYER_ARMOR | PunchyApi.LAYER_BURN | PunchyApi.LAYER_FROST | PunchyApi.LAYER_MUD
			| PunchyApi.LAYER_SWEAT | PunchyApi.LAYER_FLAMES | PunchyApi.LAYER_OVERLAYS;

	/** In radians. Swords and heads stay below this, blocks are above. */
	private static final float TURNED_OVER = (float) Math.toRadians(60);

	private PunchyHands() { }

	public static void register() {
		if (!FabricLoader.getInstance().isModLoaded("punchy")) return;
		try {
			if (PunchyApi.version() >= NEEDED) {
				PunchyApi.hideLayers(RightsHandClient.ID, PunchyHands::hide);
				PunchyApi.armTexture(RightsHandClient.ID, PunchyHands::arm);
				PunchyApi.drawItem(RightsHandClient.ID, PunchyHands::draw);
				return;
			}
		} catch (LinkageError e) {
			// The first versions do not even have a method to ask for the version
		}
		RightsHandClient.LOGGER.warn("This version of Punchy is too old, so the hands in first person stay visible");
	}

	private static HandVisibility visibility() {
		return HandVisibility.firstPerson(Minecraft.getInstance().player.getMainArm());
	}

	private static HumanoidArm side(boolean left) {
		return left ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
	}

	private static int hide(Object player, boolean left) {
		HandVisibility visibility = visibility();
		float arm = visibility.arm(side(left));
		int layers = arm <= 0 ? PunchyApi.LAYER_ARM : arm < 1 ? ON_THE_ARM : 0;
		return visibility.item(side(left)) <= 0 ? layers | PunchyApi.LAYER_ITEM : layers;
	}

	private static PunchyApi.ArmTexture arm(Object player, boolean left) {
		float arm = visibility().arm(side(left));
		return arm >= 1 ? null : PunchyApi.ArmTexture.skin().tint(Math.round(arm * 255) << 24 | 0xFFFFFF);
	}

	/** Draws a faded item in place of Punchy. @return whether it was drawn */
	private static boolean draw(PunchyApi.ItemDraw item) {
		float alpha = visibility().item(side(item.leftArm()));
		if (alpha >= 1 || !(item.stack() instanceof ItemStack stack) || !(item.player() instanceof LivingEntity player)
				|| !(item.poseStack() instanceof PoseStack poseStack) || !(item.sink() instanceof SubmitNodeCollector collector)) return false;
		ItemDisplayContext context = context(item.displayContext());
		if (context == null) return false;
		// Not reused for the next item, 26.2 only draws it later
		ItemStackRenderState state = new ItemStackRenderState();
		Vector3f up = prepare(state, stack, context, player);
		if (context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
			// Punchy holds items like in third person, except for those that would be turned over by that, above all blocks
			ItemDisplayContext first = item.leftArm() ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
			if (up.angle(prepare(state, stack, first, player)) < TURNED_OVER) prepare(state, stack, context, player);
		}
		state.submit(poseStack, FadingCollector.of(collector, alpha), item.light(), item.overlay(), 0);
		return true;
	}

	private static ItemDisplayContext context(String name) {
		for (ItemDisplayContext context : ItemDisplayContext.values()) {
			if (context.getSerializedName().equals(name)) return context;
		}
		return null;
	}

	/** @return where the upper side of the model points to */
	private static Vector3f prepare(ItemStackRenderState state, ItemStack stack, ItemDisplayContext context, LivingEntity player) {
		Minecraft.getInstance().getItemModelResolver().updateForLiving(state, stack, context, player);
		PoseStack.Pose pose = new PoseStack().last();
		var layer = (LayerRenderStateAccessor) ((ItemStackRenderStateAccessor) state).rightshand$firstLayer();
		layer.rightshand$itemTransform().apply(context.leftHand(), pose);
		return pose.pose().transformDirection(new Vector3f(0, 1, 0));
	}
}
