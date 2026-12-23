package dev.rightshand;

import com.timi2506.minecrafttouchbar.api.LiveActivityButton;
import com.timi2506.minecrafttouchbar.api.LiveActivityProgressStyle;
import com.timi2506.minecrafttouchbar.api.MinecraftTouchBarPlugin;
import com.timi2506.minecrafttouchbar.api.TouchBarAPI;
import com.timi2506.minecrafttouchbar.api.TouchBarControl;
import com.timi2506.minecrafttouchbar.api.TouchBarControlKind;
import com.timi2506.minecrafttouchbar.api.TouchBarLiveActivity;
import dev.rightshand.config.ConfigScreen;
import dev.rightshand.config.ModConfig;
import dev.rightshand.map.MapMods;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.Rights;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Buttons on the Touch Bar of a MacBook, and how far fetching all regions is. Only loaded by the mod MinecraftTouchBar,
 * which is optional. It may start before this mod, so nothing here can expect the settings or translations right away.
 */
public final class TouchBarPlugin implements MinecraftTouchBarPlugin {
	private static final String PREFIX = RightsHandClient.ID + "_";
	private static final String PULL = PREFIX + "pull";
	private static final int STOP_COLOR = 0xFFFF5555;

	private static boolean initialized;
	private static boolean failed;
	/** The percentage on the Touch Bar, or -1 while nothing is fetched. */
	private static int shownPercent = -1;

	@Override
	public String getPluginId() {
		return RightsHandClient.ID;
	}

	@Override
	public String getPluginName() {
		return "Rights Hand";
	}

	@Override
	public String getPluginDescription() {
		return Component.translatable("rightshand.touchbar.description").getString();
	}

	@Override
	public boolean hasConfigScreen() {
		return true;
	}

	@Override
	public Screen createConfigScreen(Screen parent) {
		return new ConfigScreen(parent);
	}

	@Override
	public void onInitialize() {
		if (initialized) return;
		initialized = true;
		attempt(() -> {
			registerControls();
			ClientTickEvents.END_CLIENT_TICK.register(minecraft -> attempt(() -> showPull(minecraft)));
		});
	}

	/** Version 1.0.0 of MinecraftTouchBar calls this one instead. */
	public void onInitializeTouchBar(TouchBarAPI api) {
		this.onInitialize();
	}

	private static void registerControls() {
		List<String> menu = new ArrayList<>();
		// The names here are only seen until the game has loaded its translations
		register(menu, control("rights", "Rights", TouchBarControlKind.STATUS_BADGE, "iron_pickaxe", TouchBarPlugin::rightsText));
		register(menu, toggle("enabled", "Rights Hand", "lever", () -> "Rights Hand", config -> config.enabled, RightsHandClient::toggle));
		// Has more than two states like its key, so it does not matter which one the Touch Bar expects next
		register(menu, control("overlay", "Overlay", TouchBarControlKind.TOGGLE, "spyglass", () -> settingText("overlay_", RightsHandClient::overlayState))
				.stateSupplier(() -> is(config -> config.shownKinds() != 0))
				.onToggle(state -> run("overlay", RightsHandClient::toggleOverlay)));
		register(menu, button("colors", "Overlay colors", "painting", () -> settingText("colors_", RightsHandClient::colorsState), RightsHandClient::toggleColors));
		if (MapMods.hasWaypoints()) {
			register(menu, toggle("waypoints", "Region names", "name_tag", () -> text("rightshand.option.waypoints"), config -> config.waypoints, RightsHandClient::toggleWaypoints));
		}
		register(menu, button("recheck", "Check rights again", "ender_eye", () -> text("key.rightshand.recheck"), RightsHandClient::recheck));
		register(menu, button("pull", "Fetch all regions", "filled_map", () -> text(isPulling() ? "rightshand.touchbar.stop" : "rightshand.touchbar.pull"), RightsHandClient::togglePull));
		register(menu, button("settings", "Settings", "comparator", () -> text("rightshand.touchbar.settings"), TouchBarPlugin::openSettings));
		TouchBarAPI.registerPresetMenu(RightsHandClient.ID, "Rights Hand", "minecraft:iron_pickaxe", menu);
	}

	private static void register(List<String> menu, TouchBarControl.Builder builder) {
		TouchBarControl control = builder.build();
		TouchBarAPI.registerControl(control);
		menu.add(control.getWidgetId());
	}

	private static TouchBarControl.Builder control(String name, String label, TouchBarControlKind kind, String item, Supplier<String> text) {
		// The Touch Bar does not keep the names of different mods apart
		return TouchBarControl.builder(PREFIX + name).pluginId(RightsHandClient.ID).label(label).kind(kind).iconItem("minecraft:" + item).labelSupplier(text);
	}

	private static TouchBarControl.Builder button(String name, String label, String item, Supplier<String> text, Consumer<Minecraft> action) {
		return control(name, label, TouchBarControlKind.BUTTON, item, text).onClick(() -> run(name, action));
	}

	private static TouchBarControl.Builder toggle(String name, String label, String item, Supplier<String> text, Predicate<ModConfig> setting, Consumer<Minecraft> action) {
		return control(name, label, TouchBarControlKind.TOGGLE, item, text)
				.stateSupplier(() -> is(setting))
				.onToggle(state -> run(name, minecraft -> {
					if (is(setting) != state) action.accept(minecraft);
				}));
	}

	/** Does the same as a key of the mod, then shows the result. */
	private static void run(String name, Consumer<Minecraft> action) {
		Minecraft minecraft = Minecraft.getInstance();
		minecraft.execute(() -> {
			// The settings screen would go on showing the old values
			if (minecraft.player != null && !(minecraft.gui.screen() instanceof ConfigScreen)) action.accept(minecraft);
			attempt(() -> TouchBarAPI.refreshControl(RightsHandClient.ID, PREFIX + name));
		});
	}

	private static void openSettings(Minecraft minecraft) {
		// Like the key, do not close a chest or a half written message
		if (minecraft.gui.screen() == null) minecraft.gui.setScreen(new ConfigScreen(null));
	}

	private static boolean is(Predicate<ModConfig> setting) {
		ModConfig config = RightsHandClient.config();
		return config != null && setting.test(config);
	}

	private static boolean isPulling() {
		RegionTracker tracker = RightsHandClient.tracker();
		return tracker != null && tracker.isPulling();
	}

	private static String text(String key, Object... values) {
		return Component.translatable(key, values).getString();
	}

	/** The same text as the message after pressing the key. */
	private static String settingText(String key, Supplier<String> state) {
		return RightsHandClient.config() == null ? "" : text("rightshand.notice." + key + state.get());
	}

	private static String rightsText() {
		Rights rights = RightsHandClient.rights();
		if (rights == Rights.UNKNOWN) return text("rightshand.touchbar.unknown");
		String key = rights == Rights.DENIED ? "rightshand.touchbar.denied" : "rightshand.touchbar.allowed";
		String region = RightsHandClient.regionName();
		return region == null ? text(key) : text(key + "_in", region);
	}

	/** Fetching can take many minutes, so it stays small at the side unless the player opens it. */
	private static void showPull(Minecraft minecraft) {
		if (minecraft.player == null || !isPulling() || !RightsHandClient.isActive()) {
			if (shownPercent >= 0) TouchBarAPI.dismissLiveActivity(PULL);
			shownPercent = -1;
			return;
		}
		RegionTracker.PullProgress progress = RightsHandClient.tracker().pullProgress();
		int percent = progress.total() == 0 ? 0 : (int) (100L * progress.done() / progress.total());
		if (percent == shownPercent) return;
		if (shownPercent < 0) {
			TouchBarAPI.showLiveActivity(TouchBarLiveActivity.builder(PULL)
					.pluginId(RightsHandClient.ID)
					.title(text("rightshand.touchbar.pull_title"))
					.subtitle(text("rightshand.touchbar.pull_subtitle"))
					.iconItem("minecraft:filled_map")
					.compactLabel(percent + "%")
					.minimizable(true)
					.startMinimized(true)
					.progressStyle(LiveActivityProgressStyle.RING)
					.durationMs(0)
					.addButton(LiveActivityButton.builder(text("rightshand.touchbar.stop"), () -> minecraft.execute(() -> RightsHandClient.tracker().stopPull()))
							.color(STOP_COLOR).dismissOnClick(true).build())
					.build());
		}
		shownPercent = percent;
		TouchBarAPI.updateLiveActivityProgress(PULL, percent / 100F, percent + "%");
	}

	/** Nothing may break when a version of MinecraftTouchBar looks different inside. */
	private static void attempt(Runnable task) {
		if (failed) return;
		try {
			task.run();
		} catch (RuntimeException | LinkageError e) {
			RightsHandClient.LOGGER.warn("Cannot use the Touch Bar, the version of MinecraftTouchBar is not supported", e);
			failed = true;
		}
	}
}
