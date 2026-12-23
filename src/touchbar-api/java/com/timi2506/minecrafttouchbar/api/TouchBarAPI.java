package com.timi2506.minecrafttouchbar.api;

import java.util.List;

public final class TouchBarAPI {
	private TouchBarAPI() { }

	public static void registerControl(TouchBarControl control) {
		throw new AssertionError();
	}

	public static void refreshControl(String pluginId, String controlId) {
		throw new AssertionError();
	}

	public static void registerPresetMenu(String pluginId, String name, String iconItem, List<String> widgetIds) {
		throw new AssertionError();
	}

	public static void showLiveActivity(TouchBarLiveActivity activity) {
		throw new AssertionError();
	}

	public static void updateLiveActivityProgress(String activityId, float progress, String compactLabel) {
		throw new AssertionError();
	}

	public static void dismissLiveActivity(String activityId) {
		throw new AssertionError();
	}
}
