package com.timi2506.minecrafttouchbar.api;

import net.minecraft.client.gui.screens.Screen;

public interface MinecraftTouchBarPlugin {
	String getPluginId();

	default String getPluginName() {
		throw new AssertionError();
	}

	default String getPluginDescription() {
		throw new AssertionError();
	}

	void onInitializeTouchBar(TouchBarAPI api);

	default boolean hasConfigScreen() {
		throw new AssertionError();
	}

	default Screen createConfigScreen(Screen parent) {
		throw new AssertionError();
	}
}
