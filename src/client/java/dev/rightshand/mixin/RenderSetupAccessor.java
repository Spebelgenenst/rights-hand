package dev.rightshand.mixin;

import java.util.Map;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RenderSetup.class)
public interface RenderSetupAccessor {
	/** The values are {@link TextureBindingAccessor}s. */
	@Accessor("textures")
	Map<String, ?> rightshand$textures();
}
