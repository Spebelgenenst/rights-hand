package dev.rightshand.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.rightshand.RightsHandClient;
import dev.rightshand.config.ModConfig;
import dev.rightshand.region.Outline;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Draws a grid around whole regions, like the selection of WorldEdit CUI. The walls are only a few large faces, the
 * lines on them are made by {@code grid.fsh}. So even many tall regions cost next to nothing.
 *
 * <p>Where own shaders cannot be used, real lines are drawn instead. They are not seen through blocks.
 */
public final class GridOverlay {
	/** What is left of the opacity behind blocks. */
	private static final float HIDDEN_STRENGTH = 0.35F;
	/** Lines can be up to this many blocks apart. */
	private static final int MAX_SPACING = 32;
	/** Marks in {@code grid.fsh} that a wall really starts or ends there. */
	private static final int FIRST_EDGE = 32;
	private static final int LAST_EDGE = 64;
	/** Shorter walls belong to something round, a thick line at each end would be too much. */
	private static final int MIN_EDGE = 3;

	/** Without own shaders: how far away the lines of a wall are one more block apart. */
	private static final int SPACING_DISTANCE = 12;
	private static final int LINE_LENGTH = 16;
	private static final int MAX_LINES = 16_000;

	private static RenderType visible;
	private static RenderType hidden;
	private static boolean tried;
	private static boolean failed;
	private static Matrix4f settings = new Matrix4f();

	/**
	 * A part of a wall, floor or ceiling that lies inside of the range. Both directions are axes in the order x, y, z.
	 *
	 * @param axis the third axis, 0 for x
	 * @param at   the position on it where the first direction starts, or the second one if the first one is y
	 * @param end  the same where that direction ends, for slanted walls
	 */
	private record Face(int axis, double at, double end, int fromA, int toA, int fromB, int toB, int edgesA, int edgesB, int color) {
		double at(double a, double b) {
			double along = this.axis == 0 ? (b - this.fromB) / (this.toB - this.fromB) : (a - this.fromA) / (this.toA - this.fromA);
			return this.at + along * (this.end - this.at);
		}
	}

	private GridOverlay() { }

	private static boolean isAvailable() {
		if (tried) return !failed;
		tried = true;
		if (!FaceStore.OWN_SHADERS) {
			failed = true;
			return false;
		}
		try {
			visible = TintPipeline.createGrid(() -> new Matrix4f(settings), false);
			hidden = TintPipeline.createGrid(() -> new Matrix4f(settings), true);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fail(e);
		}
		return !failed;
	}

	static void fail(Throwable reason) {
		if (failed) return;
		failed = true;
		RightsHandClient.LOGGER.warn("Cannot draw the grid with an own shader, using lines instead", reason);
	}

	/** Whether the grid was drawn that way, for tests. */
	public static boolean usesOwnShaders() {
		return tried && !failed;
	}

	public static boolean isOwn(Object renderType) {
		return visible != null && (renderType == visible || renderType == hidden);
	}

	static void submit(PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, ModConfig config) {
		if (!config.showsGrid() || RegionShapes.all().isEmpty()) return;
		List<Face> faces = collect(camera, config);
		if (faces.isEmpty()) return;
		Vec3 eye = camera.pos;
		FogData fog = camera.fogData;
		if (!isAvailable()) {
			OverlayView view = new OverlayView(eye, config.overlayRange, fog, AreaMesh.Layer.DRY);
			collector.submitCustomGeometry(poseStack, TintPipeline.lines(), (pose, buffer) -> drawLines(faces, view, pose, buffer));
			return;
		}
		settings = new Matrix4f(
				fog.environmentalStart, fog.environmentalEnd, fog.renderDistanceStart, fog.renderDistanceEnd,
				config.overlayRange, 0, 0, 0,
				0, 0, 0, 0,
				0, 0, 0, 0);
		collector.submitCustomGeometry(poseStack, hidden, (pose, buffer) -> drawFaces(faces, eye, HIDDEN_STRENGTH, pose, buffer));
		collector.submitCustomGeometry(poseStack, visible, (pose, buffer) -> drawFaces(faces, eye, 1, pose, buffer));
	}

	private static List<Face> collect(CameraRenderState camera, ModConfig config) {
		Vec3 eye = camera.pos;
		double range = Math.min(camera.fogData.renderDistanceEnd, camera.fogData.environmentalEnd);
		if (config.overlayRange > 0) range = Math.min(range, config.overlayRange);
		int minX = (int) Math.floor(eye.x - range);
		int minY = (int) Math.floor(eye.y - range);
		int minZ = (int) Math.floor(eye.z - range);
		int maxX = (int) Math.ceil(eye.x + range);
		int maxY = (int) Math.ceil(eye.y + range);
		int maxZ = (int) Math.ceil(eye.z + range);

		List<Face> faces = new ArrayList<>();
		for (RegionShapes.Shape shape : RegionShapes.all()) {
			int percent = config.grid(shape.kind());
			if (percent == 0 || shape.outline() == null) continue;
			var region = shape.region();
			int bottom = Math.max(region.minY(), minY);
			int top = Math.min(region.maxY() + 1, maxY);
			int west = Math.max(region.minX(), minX);
			int east = Math.min(region.maxX() + 1, maxX);
			int north = Math.max(region.minZ(), minZ);
			int south = Math.min(region.maxZ() + 1, maxZ);
			if (bottom >= top || west >= east || north >= south || !camera.cullFrustum.isVisible(new AABB(west, bottom, north, east, top, south))) continue;

			int color = AreaOverlay.color(percent, shape.rgb(config));
			int heightEdges = edges(region.minY(), region.maxY() + 1, minY, maxY);
			for (Outline.Wall wall : shape.outline().walls()) {
				boolean alongX = Math.abs(wall.toX() - wall.fromX()) >= Math.abs(wall.toZ() - wall.fromZ());
				boolean forward = alongX ? wall.toX() > wall.fromX() : wall.toZ() > wall.fromZ();
				int start = forward ? alongX ? wall.fromX() : wall.fromZ() : alongX ? wall.toX() : wall.toZ();
				int end = forward ? alongX ? wall.toX() : wall.toZ() : alongX ? wall.fromX() : wall.fromZ();
				double across = forward == alongX ? alongX ? wall.fromZ() : wall.toX() : alongX ? wall.toZ() : wall.fromX();
				double acrossEnd = alongX ? wall.fromZ() + wall.toZ() - across : wall.fromX() + wall.toX() - across;
				int min = alongX ? minX : minZ;
				int max = alongX ? maxX : maxZ;
				int from = Math.max(start, min);
				int to = Math.min(end, max);
				double slope = (acrossEnd - across) / (end - start);
				double at = across + slope * (from - start);
				double atEnd = across + slope * (to - start);
				if (from >= to || Math.max(at, atEnd) < (alongX ? minZ : minX) || Math.min(at, atEnd) > (alongX ? maxZ : maxX)) continue;
				int edges = end - start >= MIN_EDGE ? edges(start, end, min, max) : 0;
				faces.add(alongX ? new Face(2, at, atEnd, from, to, bottom, top, edges, heightEdges, color)
						: new Face(0, at, atEnd, bottom, top, from, to, heightEdges, edges, color));
			}
			for (int y : new int[] {region.minY(), region.maxY() + 1}) {
				if (y < minY || y > maxY) continue;
				for (Outline.Floor floor : shape.outline().floors()) {
					int fromX = Math.max(floor.minX(), minX);
					int toX = Math.min(floor.maxX(), maxX);
					int fromZ = Math.max(floor.minZ(), minZ);
					int toZ = Math.min(floor.maxZ(), maxZ);
					// The walls have all the edges
					if (fromX < toX && fromZ < toZ) faces.add(new Face(1, y, y, fromX, toX, fromZ, toZ, 0, 0, color));
				}
			}
		}
		return faces;
	}

	/** Which ends lie inside of the range. */
	private static int edges(int from, int to, int min, int max) {
		return (from >= min ? FIRST_EDGE : 0) | (to <= max ? LAST_EDGE : 0);
	}

	private static void drawFaces(List<Face> faces, Vec3 eye, float strength, PoseStack.Pose pose, VertexConsumer buffer) {
		for (Face face : faces) {
			int color = ARGB.color(Math.max((int) (ARGB.alpha(face.color) * strength), OverlayView.MIN_ALPHA), face.color);
			drawCorner(face, false, false, eye, color, pose, buffer);
			drawCorner(face, false, true, eye, color, pose, buffer);
			drawCorner(face, true, true, eye, color, pose, buffer);
			drawCorner(face, true, false, eye, color, pose, buffer);
		}
	}

	private static void drawCorner(Face face, boolean endA, boolean endB, Vec3 eye, int color, PoseStack.Pose pose, VertexConsumer buffer) {
		int width = face.toA - face.fromA;
		int height = face.toB - face.fromB;
		int a = endA ? face.toA : face.fromA;
		int b = endB ? face.toB : face.fromB;
		double at = face.at(a, b);
		double x = face.axis == 0 ? at : a;
		double y = face.axis == 0 ? a : face.axis == 1 ? at : b;
		double z = face.axis == 2 ? at : b;
		buffer.addVertex(pose, (float) (x - eye.x), (float) (y - eye.y), (float) (z - eye.z))
				.setColor(color)
				.setUv(endA ? width : 0, endB ? height : 0)
				.setUv1(width, height)
				.setUv2(Math.floorMod(face.fromA, MAX_SPACING) | face.edgesA, Math.floorMod(face.fromB, MAX_SPACING) | face.edgesB)
				.setNormal(0, 0, 0);
	}

	private static void drawLines(List<Face> faces, OverlayView view, PoseStack.Pose pose, VertexConsumer buffer) {
		int left = MAX_LINES;
		for (Face face : faces) {
			double[] eye = {view.eye().x, view.eye().y, view.eye().z};
			int axisA = face.axis == 0 ? 1 : 0;
			int axisB = face.axis == 2 ? 1 : 2;
			double closestA = Math.clamp(eye[axisA], face.fromA, face.toA);
			double closestB = Math.clamp(eye[axisB], face.fromB, face.toB);
			double distance = Math.sqrt(square(face.at(closestA, closestB) - eye[face.axis]) + square(closestA - eye[axisA]) + square(closestB - eye[axisB]));
			int spacing = Math.min(Integer.highestOneBit((int) (distance / SPACING_DISTANCE) + 1), MAX_SPACING);
			left = drawLines(face, axisA, axisB, face.fromA, face.toA, face.fromB, face.toB, face.edgesA, spacing, eye, view, pose, buffer, left);
			left = drawLines(face, axisB, axisA, face.fromB, face.toB, face.fromA, face.toA, face.edgesB, spacing, eye, view, pose, buffer, left);
			if (left <= 0) return;
		}
	}

	/** Lines from one end of the face to the other, next to each other along the axis across. */
	private static int drawLines(Face face, int across, int along, int first, int last, int from, int to, int edges, int spacing, double[] eye,
			OverlayView view, PoseStack.Pose pose, VertexConsumer buffer, int left) {
		double[] ends = new double[3];
		ends[along] = to - from;
		// Slanted walls only are along x and z
		if (along != 1 && across == 1) ends[face.axis] = face.end - face.at;
		Vec3 direction = new Vec3(ends[0], ends[1], ends[2]).normalize();
		for (int i = first; i <= last; i++) {
			boolean edge = i == first && (edges & FIRST_EDGE) != 0 || i == last && (edges & LAST_EDGE) != 0;
			if (!edge && Math.floorMod(i, spacing) != 0) continue;
			for (int start = from; start < to; start += LINE_LENGTH) {
				if (left-- <= 0) return 0;
				for (int end : new int[] {start, Math.min(start + LINE_LENGTH, to)}) {
					double[] place = new double[3];
					place[across] = i;
					place[along] = end;
					place[face.axis] = face.at(across < along ? i : end, across < along ? end : i);
					float x = (float) (place[0] - eye[0]);
					float y = (float) (place[1] - eye[1]);
					float z = (float) (place[2] - eye[2]);
					int alpha = (int) (ARGB.alpha(face.color) * (edge ? 1 : 0.55F) * view.visible(x, y, z));
					buffer.addVertex(pose, x, y, z).setColor(ARGB.color(Math.max(alpha, OverlayView.MIN_ALPHA), face.color))
							.setNormal(pose, (float) direction.x, (float) direction.y, (float) direction.z).setLineWidth(edge ? OverlayView.LINE_WIDTH : 1.5F);
				}
			}
		}
		return left;
	}

	private static double square(double value) {
		return value * value;
	}
}
