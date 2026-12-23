package com.timi2506.minecrafttouchbar.api;

public class TouchBarLiveActivity {
	private TouchBarLiveActivity() { }

	public static Builder builder(String id) {
		throw new AssertionError();
	}

	public static final class Builder {
		private Builder() { }

		/** Not in the guide, but in the source of version 1.0.0. The switch for each plugin in the settings goes by it. */
		public Builder pluginId(String pluginId) {
			throw new AssertionError();
		}

		public Builder title(String title) {
			throw new AssertionError();
		}

		public Builder subtitle(String subtitle) {
			throw new AssertionError();
		}

		public Builder iconItem(String itemId) {
			throw new AssertionError();
		}

		public Builder compactLabel(String label) {
			throw new AssertionError();
		}

		public Builder minimizable(boolean minimizable) {
			throw new AssertionError();
		}

		public Builder startMinimized(boolean minimized) {
			throw new AssertionError();
		}

		public Builder progressStyle(LiveActivityProgressStyle style) {
			throw new AssertionError();
		}

		public Builder durationMs(long duration) {
			throw new AssertionError();
		}

		public Builder addButton(LiveActivityButton button) {
			throw new AssertionError();
		}

		public TouchBarLiveActivity build() {
			throw new AssertionError();
		}
	}
}
