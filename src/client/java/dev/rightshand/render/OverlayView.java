package dev.rightshand.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.rightshand.region.RegionColor;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the overlay corner by corner in each frame. That is fine for the few lines, faces only come here if they cannot
 * stay on the graphics card.
 *
 * @param range where the overlay ends, or 0
 * @param fog   the game does not apply it to colored shapes
 * @param layer what to draw besides the dry faces
 */
record OverlayView(Vec3 eye, int range, FogData fog, AreaMesh.Layer layer) {
	/** "Improved Transparency" breaks what lies behind anything fainter than one percent, for example water. */
	static final int MIN_ALPHA = 3;
	static final float LINE_WIDTH = 3;
	/** With a limited distance the outer part of the overlay fades out. Also in {@code tint.vsh} and {@code grid.fsh}. */
	private static final float FADE_START = 0.7F;
	/** Half of the diagonal of a section. */
	private static final float SECTION_RADIUS = 14;
	/** Haze that spreads over at least this many blocks looks the same with one strength per section. */
	private static final float THIN_FOG = 512;

	/**
	 * @param color opacity and color, regions with an own color only take the opacity
	 * @param kinds which kinds of areas to draw, see {@link AreaMesh}
	 */
	void submitFaces(PoseStack poseStack, SubmitNodeCollector collector, RenderType type, List<AreaMesh> meshes, int color, int kinds, int except) {
		collector.submitCustomGeometry(poseStack, type, (pose, buffer) -> {
			for (AreaMesh mesh : meshes) this.drawFaces(mesh, pose, buffer, color, kinds, except);
		});
	}

	void submitLines(PoseStack poseStack, SubmitNodeCollector collector, List<AreaMesh> meshes, int color, int kind) {
		collector.submitCustomGeometry(poseStack, TintPipeline.lines(), (pose, buffer) -> {
			for (AreaMesh mesh : meshes) {
				if (mesh.lines().length > 0) this.drawLines(mesh, pose, buffer, color, kind);
			}
		});
	}

	/** Whether nothing of the section can be seen anymore. */
	boolean isGone(AreaMesh mesh) {
		float x = this.centerX(mesh);
		float y = this.centerY(mesh);
		float z = this.centerZ(mesh);
		float closest = length(x, y, z) - SECTION_RADIUS;
		return closest >= this.fog.environmentalEnd || this.range > 0 && closest >= this.range
				|| length(x, 0, z) - SECTION_RADIUS >= this.fog.renderDistanceEnd;
	}

	private float centerX(AreaMesh mesh) {
		return (float) ((mesh.bounds().minX + mesh.bounds().maxX) / 2 - this.eye.x);
	}

	private float centerY(AreaMesh mesh) {
		return (float) ((mesh.bounds().minY + mesh.bounds().maxY) / 2 - this.eye.y);
	}

	private float centerZ(AreaMesh mesh) {
		return (float) ((mesh.bounds().minZ + mesh.bounds().maxZ) / 2 - this.eye.z);
	}

	/** Whether the fog changes visibly from one side of the section to the other. */
	private boolean fades(float x, float y, float z) {
		float farthest = length(x, y, z) + SECTION_RADIUS;
		boolean thin = this.fog.environmentalEnd - this.fog.environmentalStart >= THIN_FOG;
		return farthest > this.fog.renderDistanceStart || !thin && farthest > this.fog.environmentalStart
				|| this.range > 0 && farthest > this.range * FADE_START;
	}

	private void drawFaces(AreaMesh mesh, PoseStack.Pose pose, VertexConsumer buffer, int color, int kinds, int except) {
		float x = this.centerX(mesh);
		float y = this.centerY(mesh);
		float z = this.centerZ(mesh);
		boolean fades = this.fades(x, y, z);
		float same = fades ? 0 : this.visible(x, y, z);
		long[] corners = mesh.faces();
		for (int i = 0; i < corners.length; i += 4) {
			long corner = corners[i];
			int kind = Corner.kind(corner);
			if ((kind & kinds) == 0 || (kind & except) != 0 || this.isOtherLayer(corner)) continue;
			// The faces lie along the axes, so this is enough to find the side they are seen from
			float x0 = Corner.x(corner) + x - 8;
			float y0 = Corner.y(corner) + y - 8;
			float z0 = Corner.z(corner) + z - 8;
			float ax = Corner.x(corners[i + 1]) - Corner.x(corner);
			float ay = Corner.y(corners[i + 1]) - Corner.y(corner);
			float az = Corner.z(corners[i + 1]) - Corner.z(corner);
			float bx = Corner.x(corners[i + 3]) - Corner.x(corner);
			float by = Corner.y(corners[i + 3]) - Corner.y(corner);
			float bz = Corner.z(corners[i + 3]) - Corner.z(corner);
			if (x0 * (ay * bz - az * by) + y0 * (az * bx - ax * bz) + z0 * (ax * by - ay * bx) > 0) continue;
			int tone = tone(corner, color);
			for (int j = i; j < i + 4; j++) {
				float cornerX = Corner.x(corners[j]) + x - 8;
				float cornerY = Corner.y(corners[j]) + y - 8;
				float cornerZ = Corner.z(corners[j]) + z - 8;
				buffer.addVertex(pose, cornerX, cornerY, cornerZ).setColor(faded(tone, fades ? this.visible(cornerX, cornerY, cornerZ) : same));
			}
		}
	}

	private void drawLines(AreaMesh mesh, PoseStack.Pose pose, VertexConsumer buffer, int color, int kind) {
		float x = this.centerX(mesh);
		float y = this.centerY(mesh);
		float z = this.centerZ(mesh);
		boolean fades = this.fades(x, y, z);
		float same = fades ? 0 : this.visible(x, y, z);
		long[] corners = mesh.lines();
		for (int i = 0; i < corners.length; i += 2) {
			long start = corners[i];
			long end = corners[i + 1];
			if (Corner.kind(start) != kind || this.isOtherLayer(start)) continue;
			// They lie along the axes as well
			float normalX = Corner.x(start) == Corner.x(end) ? 0 : 1;
			float normalY = Corner.y(start) == Corner.y(end) ? 0 : 1;
			float normalZ = normalX + normalY == 0 ? 1 : 0;
			int tone = tone(start, color);
			for (int j = i; j < i + 2; j++) {
				float endX = Corner.x(corners[j]) + x - 8;
				float endY = Corner.y(corners[j]) + y - 8;
				float endZ = Corner.z(corners[j]) + z - 8;
				buffer.addVertex(pose, endX, endY, endZ).setColor(faded(tone, fades ? this.visible(endX, endY, endZ) : same))
						.setNormal(pose, normalX, normalY, normalZ).setLineWidth(LINE_WIDTH);
			}
		}
	}

	private boolean isOtherLayer(long corner) {
		int layer = Corner.layer(corner);
		return layer != AreaMesh.Layer.DRY.ordinal() && layer != this.layer.ordinal();
	}

	private static int tone(long corner, int color) {
		int own = Corner.color(corner);
		return own == 0 ? color : ARGB.color(ARGB.alpha(color), RegionColor.rgb(own));
	}

	/** How much fog and distance leave of a place, given relative to the eye. */
	float visible(float x, float y, float z) {
		float distance = length(x, y, z);
		// The same as in the fog shader of the game
		float visible = Math.min(1 - share(distance, this.fog.environmentalStart, this.fog.environmentalEnd),
				1 - share(Math.max(length(x, 0, z), Math.abs(y)), this.fog.renderDistanceStart, this.fog.renderDistanceEnd));
		return this.range > 0 ? Math.min(visible, 1 - share(distance, this.range * FADE_START, this.range)) : visible;
	}

	private static int faded(int color, float visible) {
		return ARGB.color(Math.max((int) (ARGB.alpha(color) * visible), MIN_ALPHA), color);
	}

	private static float share(float value, float start, float end) {
		return value <= start ? 0 : value >= end ? 1 : (value - start) / (end - start);
	}

	private static float length(float x, float y, float z) {
		return (float) Math.sqrt(x * x + y * y + z * z);
	}
}
