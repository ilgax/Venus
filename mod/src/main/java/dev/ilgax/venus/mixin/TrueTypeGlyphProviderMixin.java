package dev.ilgax.venus.mixin;

import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import dev.ilgax.venus.client.ui.render.font.ConsoleShaper;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.gui.font.CodepointMap;
import org.lwjgl.util.freetype.FT_Face;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes every glyph of Venus' console font reachable by glyph index. Minecraft looks glyphs up by
 * character, but texture healing swaps letters for alternate glyphs that have no character of their
 * own. Glyph {@code n} is mapped to the private-use character {@link ConsoleShaper#GLYPH_BASE}
 * {@code + n}, so a line shaped by HarfBuzz can be drawn as an ordinary string.
 */
@Mixin(TrueTypeGlyphProvider.class)
public abstract class TrueTypeGlyphProviderMixin {
    @Shadow private FT_Face face;

    @Shadow @Final private CodepointMap<Object> glyphs;

    private static MethodHandle venus$newEntry;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void venus$mapGlyphIndices(CallbackInfo ci) {
        FT_Face face = this.face;
        if (face == null || !ConsoleShaper.isConsoleFamily(face.family_nameString())) return;
        try {
            if (venus$newEntry == null) {
                Class<?> entry = Class.forName("com.mojang.blaze3d.font.TrueTypeGlyphProvider$GlyphEntry");
                venus$newEntry =
                        MethodHandles.privateLookupIn(entry, MethodHandles.lookup())
                                .findConstructor(entry, MethodType.methodType(void.class, int.class));
            }
            int count = (int) Math.min(face.num_glyphs(), ConsoleShaper.GLYPH_SLOTS);
            for (int index = 0; index < count; index++) {
                glyphs.put(ConsoleShaper.GLYPH_BASE + index, venus$newEntry.invoke(index));
            }
            ConsoleShaper.markGlyphsMapped();
        } catch (Throwable t) {
            ConsoleShaper.disable("could not map console glyphs", t);
        }
    }
}
