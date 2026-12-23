package com.timi2506.minecrafttouchbar.api;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class TouchBarControl {
	private TouchBarControl() { }

	public static Builder builder(String id) {
		throw new AssertionError();
	}

	public String getWidgetId() {
		throw new AssertionError();
	}

	public static final class Builder {
		private Builder() { }

		public Builder pluginId(String pluginId) {
			throw new AssertionError();
		}

		public Builder label(String label) {
			throw new AssertionError();
		}

		public Builder kind(TouchBarControlKind kind) {
			throw new AssertionError();
		}

		public Builder iconItem(String itemId) {
			throw new AssertionError();
		}

		public Builder onClick(Runnable action) {
			throw new AssertionError();
		}

		public Builder onToggle(Consumer<Boolean> action) {
			throw new AssertionError();
		}

		public Builder labelSupplier(Supplier<String> label) {
			throw new AssertionError();
		}

		public Builder stateSupplier(BooleanSupplier state) {
			throw new AssertionError();
		}

		public TouchBarControl build() {
			throw new AssertionError();
		}
	}
}
