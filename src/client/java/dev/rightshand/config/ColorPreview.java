package dev.rightshand.config;

import java.util.function.IntSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;

/** Shows the overlay's tint and border line on something like grass. */
final class ColorPreview extends AbstractWidget {
	private static final int GROUND = 0xFF6A9A3F;

	private final IntSupplier color;
	private final IntSupplier tint;
	private final IntSupplier line;

	ColorPreview(IntSupplier color, IntSupplier tint, IntSupplier line) {
		super(0, 0, 150, 20, Component.empty());
		this.color = color;
		this.tint = tint;
		this.line = line;
		this.active = false;
	}

	// Minecraft calls the first one up to 26.3 and the second one since 26.4. Only one of them overrides something, depending on the version.

	protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		this.draw(graphics);
	}

	protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
		this.draw(graphics);
	}

	private void draw(GuiGraphicsExtractor graphics) {
		int middle = this.getX() + this.getWidth() / 2;
		graphics.fill(this.getX(), this.getY(), this.getRight(), this.getBottom(), GROUND);
		graphics.fill(middle, this.getY(), this.getRight(), this.getBottom(), ARGB.color(this.tint.getAsInt() * 255 / 100, this.color.getAsInt()));
		graphics.fill(middle - 1, this.getY(), middle + 1, this.getBottom(), ARGB.color(this.line.getAsInt() * 255 / 100, this.color.getAsInt()));
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) { }
}
