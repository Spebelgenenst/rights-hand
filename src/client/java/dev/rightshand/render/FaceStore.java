package dev.rightshand.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import dev.rightshand.RightsHandClient;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * Keeps the faces of the overlay on the graphics card, so they are sent once and not in every frame. Colors, fog and
 * which layer to show are worked out there as well, see {@code tint.vsh}.
 *
 * <p>The game draws one empty face for us, and while it does so {@link #draw} draws the stored ones instead. That way
 * they are part of all the passes of "Improved Transparency" without knowing anything about them.
 */
public final class FaceStore {
	/** Four {@link Corner}s. */
	private static final int FACE_BYTES = 4 * Long.BYTES;
	private static final int FIRST_CAPACITY = 1 << 15;
	/** The corners of more faces cannot be counted with two bytes. */
	private static final int MAX_FACES_PER_DRAW = 1 << 14;
	private static final int MAX_DRAWS = 512;
	/** Shader packs replace the shaders of the game and know nothing about ours. */
	static final boolean OWN_SHADERS = !FabricLoader.getInstance().isModLoaded("iris") && !Boolean.getBoolean("rightshand.simpleOverlay");

	/** Null until it is needed the first time. */
	private static RenderType type;
	private static boolean tried;
	private static boolean failed;
	/** What other shapes in the game look like, so the empty face can be built. */
	private static Object emptyFormat;

	private static GpuBuffer faces;
	/** In faces, like all the other numbers. */
	private static int capacity;
	private static GpuBuffer indices;
	/** Free places, start and length. They never touch each other. */
	private static final TreeMap<Integer, Integer> FREE = new TreeMap<>();
	private static ByteBuffer upload;

	private static Matrix4f settings = new Matrix4f();
	/** What to draw in this frame: start in the upper and length in the lower half. */
	private static long[] ranges = new long[64];
	private static int rangeCount;

	private FaceStore() { }

	/** Whether faces can be kept here. Otherwise they have to be drawn the old way. */
	static boolean isAvailable() {
		if (tried) return type != null && !failed;
		tried = true;
		if (!OWN_SHADERS) return false;
		try {
			emptyFormat = com.mojang.blaze3d.vertex.DefaultVertexFormat.class.getField("POSITION_COLOR").get(null);
			type = TintPipeline.create(() -> new Matrix4f(settings));
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fail(e);
		}
		return type != null && !failed;
	}

	/** Goes back to the old way of drawing for the rest of the game. The memory is freed in the next tick, it might be in use. */
	public static void fail(Throwable reason) {
		if (failed) return;
		failed = true;
		RightsHandClient.LOGGER.warn("Cannot keep the overlay on the graphics card, it is slower without", reason);
		rangeCount = 0;
		AreaOverlay.rebuildEverything();
	}

	/** Called when drawing went wrong. @return false if this is not about the overlay */
	public static boolean fail(String typeName, RuntimeException reason) {
		if (TintPipeline.isGrid(typeName)) {
			GridOverlay.fail(reason);
		} else if (isOwn(typeName)) {
			fail(reason);
		} else {
			return false;
		}
		return true;
	}

	public static boolean isOwn(Object renderType) {
		return type != null && renderType == type;
	}

	public static boolean isOwn(String typeName) {
		return TintPipeline.NAME.equals(typeName);
	}

	public static Object emptyFormat() {
		return emptyFormat;
	}

	/** @return where the faces are now */
	static int add(long[] corners) {
		int count = corners.length / 4;
		int start = reserve(count);
		int bytes = count * FACE_BYTES;
		if (upload == null || upload.capacity() < bytes) {
			if (upload != null) MemoryUtil.memFree(upload);
			upload = MemoryUtil.memAlloc(Math.max(bytes, 1 << 16));
		}
		upload.clear();
		upload.asLongBuffer().put(corners);
		upload.limit(bytes);
		RenderSystem.getDevice().createCommandEncoder().writeToBuffer(faces.slice((long) start * FACE_BYTES, bytes), upload);
		return start;
	}

	static void remove(int start, int count) {
		Map.Entry<Integer, Integer> before = FREE.floorEntry(start);
		if (before != null && before.getKey() + before.getValue() == start) {
			start = before.getKey();
			count += before.getValue();
		}
		Integer after = FREE.remove(start + count);
		FREE.put(start, after == null ? count : count + after);
	}

	/** Gives all the memory back. */
	static void clear() {
		if (faces != null) faces.close();
		if (indices != null) indices.close();
		if (upload != null) MemoryUtil.memFree(upload);
		faces = null;
		indices = null;
		upload = null;
		capacity = 0;
		FREE.clear();
		rangeCount = 0;
	}

	/** Bytes on the graphics card, for tests. */
	static long size() {
		return (long) capacity * FACE_BYTES;
	}

	private static int reserve(int count) {
		for (Map.Entry<Integer, Integer> place : FREE.entrySet()) {
			if (place.getValue() < count) continue;
			int start = place.getKey();
			int rest = place.getValue() - count;
			FREE.remove(start);
			if (rest > 0) FREE.put(start + count, rest);
			return start;
		}
		grow(count);
		return reserve(count);
	}

	private static void grow(int count) {
		int newCapacity = Math.max(FIRST_CAPACITY, Math.max(capacity + count, capacity + capacity / 2));
		GpuBuffer bigger = RenderSystem.getDevice().createBuffer(() -> "Rights Hand overlay",
				GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC, (long) newCapacity * FACE_BYTES);
		if (faces != null) {
			CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
			encoder.copyToBuffer(faces.slice(0, size()), bigger.slice(0, size()));
			faces.close();
		}
		faces = bigger;
		int added = capacity;
		capacity = newCapacity;
		remove(added, newCapacity - added);
	}

	/** Forgets what the last frame has drawn. */
	static void beginFrame() {
		rangeCount = 0;
	}

	static void show(int start, int count) {
		if (rangeCount == ranges.length) ranges = Arrays.copyOf(ranges, rangeCount * 2);
		ranges[rangeCount++] = (long) start << 32 | count;
	}

	/**
	 * Draws everything that was shown since {@link #beginFrame}.
	 *
	 * @param range     where the overlay ends, or 0
	 * @param deniedTint opacity in percent, the same for ownTint
	 * @param kinds     the kinds of areas to draw
	 */
	static void submit(PoseStack poseStack, SubmitNodeCollector collector, Vec3 eye, AreaMesh.Layer layer, FogData fog, int range,
			int deniedColor, int ownColor, int deniedTint, int ownTint, int kinds) {
		if (rangeCount == 0) return;
		joinRanges();
		if (indices == null) indices = createIndices();
		int sectionX = (int) Math.floor(eye.x / 16);
		int sectionY = (int) Math.floor(eye.y / 16);
		int sectionZ = (int) Math.floor(eye.z / 16);
		settings = new Matrix4f(
				sectionX & 255, sectionY & 255, sectionZ & 255, layer.ordinal(),
				(float) (eye.x - sectionX * 16.0), (float) (eye.y - sectionY * 16.0), (float) (eye.z - sectionZ * 16.0), kinds,
				deniedColor & 0xFFFFFF, ownColor & 0xFFFFFF, deniedTint << 8 | ownTint, range,
				fog.environmentalStart, fog.environmentalEnd, fog.renderDistanceStart, fog.renderDistanceEnd);
		collector.submitCustomGeometry(poseStack, type, (pose, buffer) -> {
			for (int i = 0; i < 4; i++) buffer.addVertex(0, 0, 0).setColor(0);
		});
	}

	/** Neighbors become one, that saves draw calls. */
	private static void joinRanges() {
		Arrays.sort(ranges, 0, rangeCount);
		int count = 0;
		for (int i = 0; i < rangeCount; i++) {
			if (count > 0 && start(ranges[count - 1]) + length(ranges[count - 1]) == start(ranges[i])) {
				ranges[count - 1] += length(ranges[i]);
			} else {
				ranges[count++] = ranges[i];
			}
		}
		rangeCount = count;
	}

	private static int start(long range) {
		return (int) (range >>> 32);
	}

	private static int length(long range) {
		return (int) range;
	}

	/** Two triangles per face. The game has the same, but could replace it while we use it. */
	private static GpuBuffer createIndices() {
		ByteBuffer data = MemoryUtil.memAlloc(MAX_FACES_PER_DRAW * 6 * Short.BYTES);
		try {
			for (int corner = 0; corner < MAX_FACES_PER_DRAW * 4; corner += 4) {
				for (int offset : new int[] {0, 1, 2, 2, 3, 0}) data.putShort((short) (corner + offset));
			}
			return RenderSystem.getDevice().createBuffer(() -> "Rights Hand overlay indices", GpuBuffer.USAGE_INDEX, data.flip());
		} finally {
			MemoryUtil.memFree(data);
		}
	}

	/** Called in place of drawing the empty face. Everything but the buffers is already set up. */
	public static void draw(RenderPass pass) {
		if (rangeCount == 0 || faces == null) return;
		pass.setVertexBuffer(0, faces.slice());
		pass.setIndexBuffer(indices, IndexType.SHORT);
		boolean together = RenderSystem.getDevice().getDeviceInfo().features().multiDrawDirectSeparate();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PointerBuffer firstIndices = stack.callocPointer(MAX_DRAWS);
			IntBuffer counts = stack.mallocInt(MAX_DRAWS);
			IntBuffer firstCorners = stack.mallocInt(MAX_DRAWS);
			for (int i = 0; i < rangeCount; i++) {
				int end = start(ranges[i]) + length(ranges[i]);
				for (int start = start(ranges[i]); start < end; start += MAX_FACES_PER_DRAW) {
					int indexCount = Math.min(end - start, MAX_FACES_PER_DRAW) * 6;
					if (!together) {
						pass.drawIndexed(indexCount, 1, 0, start * 4, 0);
						continue;
					}
					counts.put(indexCount);
					firstCorners.put(start * 4);
					if (!counts.hasRemaining()) drawTogether(pass, firstIndices, counts, firstCorners);
				}
			}
			if (counts.position() > 0) drawTogether(pass, firstIndices, counts, firstCorners);
		}
	}

	private static void drawTogether(RenderPass pass, PointerBuffer firstIndices, IntBuffer counts, IntBuffer firstCorners) {
		int count = counts.position();
		pass.multiDrawIndexed(firstIndices, counts.flip(), firstCorners.flip(), count);
		counts.clear();
		firstCorners.clear();
	}
}
