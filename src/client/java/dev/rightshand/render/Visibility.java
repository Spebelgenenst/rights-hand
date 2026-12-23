package dev.rightshand.render;

import dev.rightshand.RightsHandClient;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;

/**
 * Whether a chunk section is hidden behind mountains or under the ground. The game knows that already, because it does
 * not draw hidden sections either. With Sodium installed Sodium knows it instead.
 */
final class Visibility {
	private static final LongOpenHashSet VISIBLE = new LongOpenHashSet();
	private static MethodHandle sodiumRenderer;
	private static MethodHandle sodiumCheck;
	/** Neither the game nor Sodium could tell, so everything counts as visible. */
	private static boolean unknown;
	private static Object sodium;

	static {
		if (FabricLoader.getInstance().isModLoaded("sodium")) {
			try {
				Class<?> renderer = Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer");
				MethodHandles.Lookup lookup = MethodHandles.publicLookup();
				sodiumRenderer = lookup.findStatic(renderer, "instanceNullable", MethodType.methodType(renderer))
						.asType(MethodType.methodType(Object.class));
				sodiumCheck = lookup.findVirtual(renderer, "isBoxVisible", MethodType.methodType(boolean.class, double.class, double.class,
						double.class, double.class, double.class, double.class))
						.asType(MethodType.methodType(boolean.class, Object.class, double.class, double.class, double.class, double.class, double.class, double.class));
			} catch (ReflectiveOperationException | LinkageError e) {
				giveUp(e);
			}
		}
	}

	private Visibility() { }

	private static void giveUp(Throwable reason) {
		RightsHandClient.LOGGER.warn("This version of Sodium does not tell what is hidden, the overlay is a bit slower without", reason);
		sodiumCheck = null;
		sodium = null;
		unknown = true;
	}

	/** Has to be called once per frame. */
	static void update() {
		if (unknown) return;
		if (sodiumCheck != null) {
			try {
				sodium = (Object) sodiumRenderer.invokeExact();
			} catch (Throwable e) {
				giveUp(e);
			}
			return;
		}
		VISIBLE.clear();
		for (var section : Minecraft.getInstance().levelRenderer.visibleSections()) VISIBLE.add(section.getSectionNode());
	}

	/** @param section the bounds of a section */
	static boolean isVisible(AABB section) {
		if (unknown) return true;
		int x = SectionPos.blockToSectionCoord(section.getCenter().x);
		int y = SectionPos.blockToSectionCoord(section.getCenter().y);
		int z = SectionPos.blockToSectionCoord(section.getCenter().z);
		if (sodiumCheck == null) {
			// Some other mod draws the world
			return VISIBLE.isEmpty() || VISIBLE.contains(SectionPos.asLong(x, y, z));
		}
		if (sodium == null) return true;
		try {
			// Only the middle: Sodium also looks at the neighbors of everything that touches the edge
			return (boolean) sodiumCheck.invokeExact(sodium, (x << 4) + 4.0, (y << 4) + 4.0, (z << 4) + 4.0, (x << 4) + 12.0, (y << 4) + 12.0, (z << 4) + 12.0);
		} catch (Throwable e) {
			giveUp(e);
			return true;
		}
	}
}
