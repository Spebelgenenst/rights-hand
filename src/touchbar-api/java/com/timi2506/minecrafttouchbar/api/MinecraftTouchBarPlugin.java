package com.timi2506.minecrafttouchbar.api;

import net.minecraft.client.gui.screens.Screen;

public interface MinecraftTouchBarPlugin {
	String getPluginId();

	String getPluginName();

	String getPluginDescription();

	void onInitialize();

	default boolean hasConfigScreen() {
		throw new AssertionError();
	}

	default Screen createConfigScreen(Screen parent) {
		throw new AssertionError();
	}
}
