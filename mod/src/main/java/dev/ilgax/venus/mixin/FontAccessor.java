package dev.ilgax.venus.mixin;

import net.minecraft.client.gui.Font;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes the glyph provider behind Minecraft's font so Venus can build fonts that default to its own typefaces. */
@Mixin(Font.class)
public interface FontAccessor {
    @Accessor("provider")
    Font.Provider venus$provider();
}
