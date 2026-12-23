package dev.rightshand.mixin.xaero;

import dev.rightshand.map.MapMods;
import dev.rightshand.map.MinimapHighlighter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xaero.common.minimap.highlight.HighlighterRegistry;

/** Xaero's Minimap has no other way to add something. */
@Pseudo
@Mixin(value = HighlighterRegistry.class, remap = false)
public abstract class MinimapRegistryMixin {
	@Inject(method = "end", at = @At("HEAD"))
	private void rightshand$add(CallbackInfo info) {
		MapMods.attempt(() -> ((HighlighterRegistry) (Object) this).register(new MinimapHighlighter()));
	}
}
