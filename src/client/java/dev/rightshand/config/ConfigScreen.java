package dev.rightshand.config;

import com.mojang.serialization.Codec;
import dev.rightshand.RightsHandClient;
import dev.rightshand.map.MapMods;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.Right;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** The settings screen, built from the same parts as Minecraft's own options. */
public final class ConfigScreen extends OptionsSubScreen {
	private static final String PREFIX = "rightshand.option.";
	/** The steps of the distance slider in blocks, 0 is unlimited. */
	private static final int[] RANGES = {16, 32, 48, 64, 96, 128, 192, 256, 0};

	private EditBox servers;
	/** Three of them fit next to each other on the smallest screen. */
	private static final int FOOTER_BUTTON = 100;
	private double startScroll;

	public ConfigScreen(Screen parent) {
		super(parent, Minecraft.getInstance().options, Component.translatable("rightshand.title"));
	}

	@Override
	protected void addOptions() {
		ModConfig config = RightsHandClient.config();

		this.list.addBig(toggle("enabled", config.enabled, value -> config.enabled = value));
		this.list.addSmall(
				choice("hands", ModConfig.Hands.values(), config.hands, value -> config.hands = value),
				toggle("adventure", config.hideInAdventure, value -> config.hideInAdventure = value));
		this.list.addSmall(
				toggle("show_notice", config.showNotice, value -> config.showNotice = value),
				toggle("show_names", config.showNames, value -> config.showNames = value));
		this.list.addBig(
				slider("fade", 0, 20, config.fadeMillis / 50, value -> config.fadeMillis = value * 50,
						value -> value == 0 ? Component.translatable("options.off") : Component.translatable("rightshand.unit.ms", value * 50)));

		this.list.addHeader(Component.translatable("rightshand.header.first_person"));
		this.addView(config.firstPerson);
		this.list.addHeader(Component.translatable("rightshand.header.third_person"));
		this.addView(config.thirdPerson);
		this.list.addBig(toggle("other_players", config.otherPlayers, value -> config.otherPlayers = value));

		this.list.addHeader(Component.translatable("rightshand.header.overlay"));
		AbstractWidget global = toggle("overlay_global", config.overlayGlobal, value -> config.overlayGlobal = value).createButton(this.options);
		// Land without a region has no color of its own
		global.active = config.overlayColors == ModConfig.Colors.RIGHTS;
		this.list.addSmall(
				slider("overlay_distance", 0, RANGES.length - 1, rangeIndex(config.overlayRange), value -> config.overlayRange = RANGES[value],
						value -> RANGES[value] == 0 ? Component.translatable("rightshand.unit.unlimited") : Component.translatable("rightshand.unit.blocks", RANGES[value])).createButton(this.options),
				global);
		OptionInstance<ModConfig.Colors> colors = choice("overlay_colors", ModConfig.Colors.values(), config.overlayColors, value -> {
			config.overlayColors = value;
			// Other settings belong to it, so the screen is built again at the same place
			ConfigScreen next = new ConfigScreen(this.lastScreen);
			next.startScroll = this.list.scrollAmount();
			this.minecraft.gui.setScreen(next);
		});
		if (MapMods.hasWaypoints()) {
			this.list.addSmall(colors, toggle("waypoints", config.waypoints, value -> config.waypoints = value));
		} else {
			this.list.addBig(colors);
		}

		if (config.overlayColors == ModConfig.Colors.REGIONS) {
			this.list.addHeader(Component.translatable("rightshand.header.regions"));
			this.list.addSmall(
					toggle("overlay_regions", config.overlayRegions, value -> config.overlayRegions = value),
					percent("overlay_tint", config.regionsTint, value -> config.regionsTint = value));
			this.list.addSmall(
					percent("overlay_line", config.regionsLine, value -> config.regionsLine = value),
					percent("overlay_grid", config.regionsGrid, value -> config.regionsGrid = value));
		} else {
			this.addRegionsByRights(config);
		}

		if (MapMods.isInstalled()) {
			this.list.addHeader(Component.translatable("rightshand.header.maps"));
			this.list.addBig(toggle("maps", config.maps, value -> config.maps = value));
			this.list.addSmall(
					percent("map_tint", config.mapTint, value -> config.mapTint = value),
					percent("map_line", config.mapLine, value -> config.mapLine = value));
		}

		this.list.addHeader(Component.translatable(RightsHandClient.isOffByServer() ? "rightshand.header.servers_off" : "rightshand.header.servers"));
		this.addServers(config);

		this.list.addHeader(Component.translatable(RightsHandClient.hasServerPlugin() ? "rightshand.header.detection_plugin" : "rightshand.header.detection"));
		this.list.addSmall(
				choice("detection", RegionTracker.Mode.values(), config.detection, value -> config.detection = value),
				choice("right", Right.values(), config.right, value -> config.right = value));
		this.list.addSmall(
				slider("command_interval", 1, 30, config.secondsBetweenCommands, value -> config.secondsBetweenCommands = value,
						value -> Component.translatable("rightshand.unit.s", value)),
				slider("check_distance", 1, 32, config.blocksBetweenChecks, value -> config.blocksBetweenChecks = value,
						value -> Component.translatable("rightshand.unit.blocks", value)));
		this.list.addSmall(
				slider("recheck", 1, 120, config.minutesUntilRecheck, value -> config.minutesUntilRecheck = value,
						value -> Component.translatable("rightshand.unit.min", value)),
				slider("deny_time", 5, 300, config.denyMessageSeconds, value -> config.denyMessageSeconds = value,
						value -> Component.translatable("rightshand.unit.s", value)));
		this.addText("groups", config.myGroups, value -> config.myGroups = value);
		this.addText("deny_messages", config.denyMessages, value -> config.denyMessages = value);
	}

	private void addRegionsByRights(ModConfig config) {
		this.list.addHeader(Component.translatable("rightshand.header.other_regions"));
		this.list.addSmall(
				toggle("overlay", config.overlay, value -> config.overlay = value),
				percent("overlay_tint", config.overlayTint, value -> config.overlayTint = value));
		this.list.addSmall(
				percent("overlay_line", config.overlayLine, value -> config.overlayLine = value),
				percent("overlay_grid", config.overlayGrid, value -> config.overlayGrid = value));
		this.addColor(() -> config.overlayColor, value -> config.overlayColor = value, () -> config.overlayTint, () -> config.overlayLine);

		this.list.addHeader(Component.translatable("rightshand.header.own_regions"));
		this.list.addSmall(
				toggle("overlay_own", config.overlayOwn, value -> config.overlayOwn = value),
				percent("overlay_tint", config.ownTint, value -> config.ownTint = value));
		this.list.addSmall(
				percent("overlay_line", config.ownLine, value -> config.ownLine = value),
				percent("overlay_grid", config.ownGrid, value -> config.ownGrid = value));
		this.addColor(() -> config.ownColor, value -> config.ownColor = value, () -> config.ownTint, () -> config.ownLine);
	}

	@Override
	protected void init() {
		super.init();
		this.list.setScrollAmount(this.startScroll);
	}

	@Override
	protected void addFooter() {
		LinearLayout buttons = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
		buttons.addChild(this.profile("default", ModConfig::new));
		buttons.addChild(this.profile("info", ModConfig::info));
		buttons.addChild(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose()).width(FOOTER_BUTTON).build());
	}

	/** A button that replaces all settings. */
	private Button profile(String name, Supplier<ModConfig> settings) {
		return Button.builder(Component.translatable("rightshand.profile." + name), button -> {
			RightsHandClient.replaceConfig(settings.get());
			// A new screen shows the new values, and leaving this one saves them
			this.minecraft.gui.setScreen(new ConfigScreen(this.lastScreen));
		}).width(FOOTER_BUTTON).tooltip(Tooltip.create(Component.translatable("rightshand.profile." + name + ".tooltip"))).build();
	}

	private void addView(ModConfig.View view) {
		this.list.addSmall(
				toggle("remove_hand", view.removeHand, value -> view.removeHand = value),
				percent("hand_opacity", view.handOpacity, value -> view.handOpacity = value));
		this.list.addSmall(
				toggle("remove_item", view.removeItem, value -> view.removeItem = value),
				percent("item_opacity", view.itemOpacity, value -> view.itemOpacity = value));
	}

	private void addServers(ModConfig config) {
		String server = RightsHandClient.server();
		Button button = Button.builder(Component.empty(), pressed -> {
			boolean listed = ServerList.names(config.servers, server);
			this.servers.setValue(listed ? ServerList.remove(config.servers, server) : ServerList.add(config.servers, server));
		}).build();
		Runnable refresh = () -> {
			boolean named = server != null && ServerList.names(config.servers, server);
			boolean covered = server != null && !named && ServerList.contains(config.servers, server);
			button.active = server != null && !covered;
			button.setMessage(Component.translatable("rightshand.servers." + (server == null ? "none" : named ? "remove" : covered ? "covered" : "add")));
		};
		OptionInstance<ServerList.Mode> mode = choice("servers", ServerList.Mode.values(), config.serverMode, value -> config.serverMode = value);
		this.list.addSmall(mode.createButton(this.options), button);
		this.servers = this.addText("server_list", config.servers, value -> {
			config.servers = value;
			refresh.run();
		});
		refresh.run();
	}

	private EditBox addText(String key, String value, Consumer<String> setter) {
		Component name = Component.translatable(PREFIX + key);
		EditBox box = new EditBox(this.font, 150, 20, name);
		box.setMaxLength(2000);
		box.setValue(value);
		box.setTooltip(Tooltip.create(Component.translatable(PREFIX + key + ".tooltip")));
		box.setResponder(setter);
		this.list.addSmall(new StringWidget(150, 20, name, this.font), box);
		return box;
	}

	private static OptionInstance<Boolean> toggle(String key, boolean value, Consumer<Boolean> setter) {
		return OptionInstance.createBoolean(PREFIX + key, tooltip(key), value, setter::accept);
	}

	private void addColor(IntSupplier color, IntConsumer setter, IntSupplier tint, IntSupplier line) {
		this.list.addSmall(channel("red", 16, color, setter), channel("green", 8, color, setter));
		this.list.addSmall(channel("blue", 0, color, setter).createButton(this.options), new ColorPreview(color, tint, line));
	}

	/** @param shift the position of the channel inside the color */
	private static OptionInstance<Integer> channel(String key, int shift, IntSupplier color, IntConsumer setter) {
		return slider(key, 0, 255, color.getAsInt() >> shift & 0xFF,
				value -> setter.accept(color.getAsInt() & ~(0xFF << shift) | value << shift), value -> Component.literal(value.toString()));
	}

	private static int rangeIndex(int range) {
		for (int i = 0; i < RANGES.length; i++) if (RANGES[i] == range) return i;
		return RANGES.length - 1;
	}

	private static OptionInstance<Integer> percent(String key, int value, Consumer<Integer> setter) {
		return slider(key, 0, 20, value / 5, steps -> setter.accept(steps * 5),
				steps -> Component.translatable("rightshand.unit.percent", steps * 5));
	}

	private static OptionInstance<Integer> slider(String key, int min, int max, int value, Consumer<Integer> setter, Function<Integer, Component> label) {
		return new OptionInstance<>(PREFIX + key, tooltip(key),
				(caption, current) -> Options.genericValueLabel(caption, label.apply(current)),
				new OptionInstance.IntRange(min, max), Math.clamp(value, min, max), setter::accept);
	}

	private static <E extends Enum<E>> OptionInstance<E> choice(String key, E[] values, E value, Consumer<E> setter) {
		Codec<E> codec = Codec.INT.xmap(index -> values[index], Enum::ordinal);
		return new OptionInstance<>(PREFIX + key, tooltip(key),
				(caption, current) -> Component.translatable(PREFIX + key + "." + current.name().toLowerCase(Locale.ROOT)),
				new OptionInstance.Enum<>(List.copyOf(Arrays.asList(values)), codec), value, setter::accept);
	}

	private static <T> OptionInstance.TooltipSupplier<T> tooltip(String key) {
		return OptionInstance.cachedConstantTooltip(Component.translatable(PREFIX + key + ".tooltip"));
	}

	@Override
	public void removed() {
		RightsHandClient.config().save();
		RightsHandClient.settingsChanged();
	}
}
