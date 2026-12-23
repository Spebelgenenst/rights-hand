package dev.rightshand.render;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.HumanoidArm;

/**
 * Draws a partly visible arm in third person. The body is drawn in one piece with one opacity, so a
 * fading arm is left out there (see PlayerModelMixin) and drawn here on its own.
 */
public final class GhostArmLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
	private final ArmModel rightArm;
	private final ArmModel leftArm;

	public GhostArmLayer(RenderLayerParent<AvatarRenderState, PlayerModel> renderer) {
		super(renderer);
		PlayerModel model = renderer.getModel();
		((PlayerBody) model).rightshand$setBody();
		this.rightArm = new ArmModel(model, model.rightArm);
		this.leftArm = new ArmModel(model, model.leftArm);
	}

	@Override
	public void submit(PoseStack poseStack, SubmitNodeCollector collector, int lightCoords, AvatarRenderState state, float yRot, float xRot) {
		HandVisibility visibility = state.getDataOrDefault(HandVisibility.KEY, HandVisibility.NORMAL);
		if (visibility == HandVisibility.NORMAL || state.isInvisible) return;
		this.submitArm(this.rightArm, visibility.arm(HumanoidArm.RIGHT), poseStack, collector, lightCoords, state);
		this.submitArm(this.leftArm, visibility.arm(HumanoidArm.LEFT), poseStack, collector, lightCoords, state);
	}

	private void submitArm(ArmModel arm, float alpha, PoseStack poseStack, SubmitNodeCollector collector, int lightCoords, AvatarRenderState state) {
		if (alpha <= 0 || alpha >= 1) return;
		FadingCollector.submitModel(collector, arm, state, poseStack, RenderTypes.entityTranslucent(state.skin.body().texturePath()), lightCoords,
				LivingEntityRenderer.getOverlayCoords(state, 0), ARGB.white(alpha), state.outlineColor);
	}

	/** One arm of the player model with its sleeve, in the pose of the whole model. */
	private static final class ArmModel extends Model<AvatarRenderState> {
		private final PlayerModel player;
		private final ModelPart arm;

		private ArmModel(PlayerModel player, ModelPart arm) {
			super(new ModelPart(List.of(), Map.of("arm", arm)), RenderTypes::entityTranslucent);
			this.player = player;
			this.arm = arm;
		}

		@Override
		public void setupAnim(AvatarRenderState state) {
			this.player.setupAnim(state);
			this.root().loadPose(this.player.root().storePose());
			this.arm.visible = true;
		}
	}
}
