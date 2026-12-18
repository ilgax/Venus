package dev.ilgax.venus.client.ui.core

import net.minecraft.client.Minecraft

/**
 * Venus' own GUI scale. While a Venus screen is open the window runs at the scale picked in
 * Settings, and Minecraft's own scale comes back when it closes, so the game and HUD keep theirs.
 * Whole-number scales only, so text and lines stay crisp.
 */
internal object VenusScale {
    /** The scales offered besides Auto (0, which follows Minecraft). */
    val CHOICES = listOf(1, 2, 3, 4)

    /**
     * Puts the window on Venus' scale, or Minecraft's when Venus follows it.
     * Returns true when the scale changed, so the screen must take the new size.
     */
    fun enter(): Boolean {
        val venus = VenusEffects.guiScale
        if (venus <= 0 && !active) return false
        active = venus > 0
        return runCatching { setScale(venus.takeIf { it > 0 }) }.getOrDefault(false)
    }

    /** Gives the window back Minecraft's own scale. */
    fun leave() {
        if (!active) return
        active = false
        runCatching { setScale(null) }
    }

    /** True while the window runs at Venus' scale rather than Minecraft's. */
    private var active = false

    /** Set when the Scale setting changes, so the open panel switches on its next frame. */
    private var changed = false

    fun reapply() {
        changed = true
    }

    /** True once after [reapply]. */
    fun takeChange(): Boolean = changed.also { changed = false }

    /** The scale the window really gets for [choice] (0 is Minecraft's own), and the one it has now. */
    fun resolve(choice: Int): Pair<Int, Int> {
        val minecraft = Minecraft.getInstance()
        val requested = choice.takeIf { it > 0 } ?: minecraft.options.guiScale().get()
        return minecraft.window.calculateScale(requested, minecraft.options.forceUnicodeFont().get()) to minecraft.window.guiScale
    }

    private fun setScale(venus: Int?): Boolean {
        val minecraft = Minecraft.getInstance()
        val window = minecraft.window
        val requested = venus ?: minecraft.options.guiScale().get()
        // calculateScale caps the request at what fits the window, as Minecraft's own setting does.
        val scale = window.calculateScale(requested, minecraft.options.forceUnicodeFont().get())
        if (window.guiScale == scale) return false
        window.setGuiScale(scale)
        return true
    }
}
