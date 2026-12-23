package dev.rightshand.config;

import com.mojang.serialization.Codec;
import dev.rightshand.RightsHandClient;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.Right;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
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
				slider("fade", 0, 20, config.fadeMillis / 50, value -> config.fadeMillis = value * 50,
						value -> value == 0 ? Component.translatable("options.off") : Component.translatable("rightshand.unit.ms", value * 50)));

		this.list.addHeader(Component.translatable("rightshand.header.first_person"));
		this.addView(config.firstPerson);
		this.list.addHeader(Component.translatable("rightshand.header.third_person"));
		this.addView(config.thirdPerson);

		this.list.addHeader(Component.translatable("rightshand.header.overlay"));
		this.list.addSmall(
				slider("overlay_distance", 0, RANGES.length - 1, rangeIndex(config.overlayRange), value -> config.overlayRange = RANGES[value],
						value -> RANGES[value] == 0 ? Component.translatable("rightshand.unit.unlimited") : Component.translatable("rightshand.unit.blocks", RANGES[value])),
				toggle("overlay_in_adventure", config.overlayInAdventure, value -> config.overlayInAdventure = value));
		this.list.addSmall(
				percent("overlay_tint", config.overlayTint, value -> config.overlayTint = value),
				percent("overlay_line", config.overlayLine, value -> config.overlayLine = value));

		this.list.addHeader(Component.translatable("rightshand.header.other_regions"));
		this.list.addBig(toggle("overlay", config.overlay, value -> config.overlay = value));
		this.addColor(() -> config.overlayColor, value -> config.overlayColor = value);

		this.list.addHeader(Component.translatable("rightshand.header.own_regions"));
		this.list.addBig(toggle("overlay_own", config.overlayOwn, value -> config.overlayOwn = value));
		this.addColor(() -> config.ownColor, value -> config.ownColor = value);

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

	@Override
	protected void addFooter() {
		LinearLayout buttons = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
		buttons.addChild(Button.builder(Component.translatable("controls.reset"), button -> this.reset()).build());
		buttons.addChild(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose()).build());
	}

	private void reset() {
		RightsHandClient.resetConfig();
		// A new screen shows the new values, and leaving this one saves them
		this.minecraft.gui.setScreen(new ConfigScreen(this.lastScreen));
	}

	private void addView(ModConfig.View view) {
		this.list.addSmall(
				toggle("remove_hand", view.removeHand, value -> view.removeHand = value),
				percent("hand_opacity", view.handOpacity, value -> view.handOpacity = value));
		this.list.addSmall(
				toggle("remove_item", view.removeItem, value -> view.removeItem = value),
				percent("item_opacity", view.itemOpacity, value -> view.itemOpacity = value));
	}

	private void addText(String key, String value, Consumer<String> setter) {
		Component name = Component.translatable(PREFIX + key);
		EditBox box = new EditBox(this.font, 150, 20, name);
		box.setMaxLength(500);
		box.setValue(value);
		box.setTooltip(Tooltip.create(Component.translatable(PREFIX + key + ".tooltip")));
		box.setResponder(setter);
		this.list.addSmall(new StringWidget(150, 20, name, this.font), box);
	}

	private static OptionInstance<Boolean> toggle(String key, boolean value, Consumer<Boolean> setter) {
		return OptionInstance.createBoolean(PREFIX + key, tooltip(key), value, setter::accept);
	}

	private void addColor(IntSupplier color, IntConsumer setter) {
		ModConfig config = RightsHandClient.config();
		this.list.addSmall(channel("red", 16, color, setter), channel("green", 8, color, setter));
		this.list.addSmall(channel("blue", 0, color, setter).createButton(this.options), new ColorPreview(color, () -> config.overlayTint, () -> config.overlayLine));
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
