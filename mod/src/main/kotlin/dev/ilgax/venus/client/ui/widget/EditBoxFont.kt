package dev.ilgax.venus.client.ui.widget

import dev.ilgax.venus.mixin.EditBoxAccessor
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.components.EditBox

/**
 * Sets the font of a Minecraft [EditBox], which keeps it in a final field. In the game the
 * [EditBoxAccessor] mixin does it; plain unit tests run without mixins, so there it falls back
 * to reflection on the same field.
 */
internal object EditBoxFont {
    private val field by lazy { EditBox::class.java.getDeclaredField("font").apply { isAccessible = true } }

    fun set(
        box: EditBox,
        font: Font,
    ) {
        val accessor = (box as Any) as? EditBoxAccessor
        if (accessor != null) accessor.`venus$setFont`(font) else field.set(box, font)
    }
}
