package dev.ilgax.venus.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets Venus move a text box onto a new font (another text size, GUI scale or face) without making a new box. */
@Mixin(EditBox.class)
public interface EditBoxAccessor {
    @Mutable
    @Accessor("font")
    void venus$setFont(Font font);
}
