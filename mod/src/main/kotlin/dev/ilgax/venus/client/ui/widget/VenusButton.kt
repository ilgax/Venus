package dev.ilgax.venus.client.ui.widget

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Durations
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/**
 * Standard Venus button. Softly rounded, hover-eased, with a focus ring.
 *
 * States: normal, hovered, pressed, disabled, active, danger, success.
 * Keyboard: Enter/Space activate when focused. Focus outline drawn.
 * Narration: via [AbstractWidget.defaultButtonNarrationText].
 * [leadingIcon] takes a [VenusIcons] glyph name.
 */
class VenusButton(
    x: Int = 0,
    y: Int = 0,
    width: Int,
    height: Int = VenusDimensions.BUTTON_HEIGHT,
    text: String,
    private val onPressed: () -> Unit,
) : VenusWidget(x, y, width, height, Component.literal(text)) {
    enum class Variant {
        NORMAL,
        ACTIVE,
        DANGER,
        SUCCESS,
    }

    var variant: Variant = Variant.NORMAL
    var enabled: Boolean = true
        set(value) {
            field = value
            active = value
        }
    var leadingIcon: String? = null
    var disabledReason: String? = null

    private val hover = Animation(VenusDimensions.ANIM_HOVER_MS)
    private val press = Animation(PRESS_MS)
    private var pressed = false

    fun text(value: String) {
        message = Component.literal(value)
    }

    override fun drawVenus(
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        hover.target = if (isHovered && enabled) 1f else 0f
        hover.tickFrame()
        val h = if (pressed && enabled) 1f else hover.eased()
        press.target = if (pressed && enabled && isHovered) 1f else 0f
        press.tickFrame()
        val style =
            when (variant) {
                Variant.ACTIVE, Variant.SUCCESS -> VenusControls.Style.PRIMARY
                Variant.DANGER -> VenusControls.Style.DANGER
                Variant.NORMAL -> VenusControls.Style.SECONDARY
            }
        val icon = leadingIcon?.takeIf { VenusIcons.has(it) }
        VenusControls.button(g, UiRuntime.font(), bounds, message.string, h, style, enabled, icon, press.eased())
        if (isFocused && enabled) VenusDraw.focusOutline(g, bounds)
    }

    override fun mouseClicked(
        mouseButtonEvent: MouseButtonEvent,
        doubleClick: Boolean,
    ): Boolean {
        if (!enabled || !visible) return false
        val mouseX = mouseButtonEvent.x().toInt()
        val mouseY = mouseButtonEvent.y().toInt()
        if (!bounds.contains(mouseX, mouseY)) return false
        if (mouseButtonEvent.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            pressed = true
            return true
        }
        return false
    }

    override fun mouseReleased(mouseButtonEvent: MouseButtonEvent): Boolean {
        if (!enabled || !visible) return false
        val mouseX = mouseButtonEvent.x().toInt()
        val mouseY = mouseButtonEvent.y().toInt()
        if (pressed && mouseButtonEvent.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            pressed = false
            if (bounds.contains(mouseX, mouseY)) {
                playDownSound(
                    net.minecraft.client.Minecraft
                        .getInstance()
                        .soundManager,
                )
                onPressed()
                return true
            }
        }
        return false
    }

    override fun keyPressed(keyEvent: KeyEvent): Boolean {
        if (!enabled || !isFocused) return false
        if (keyEvent.key() == InputConstants.KEY_RETURN ||
            keyEvent.key() == InputConstants.KEY_SPACE ||
            keyEvent.key() == InputConstants.KEY_NUMPADENTER
        ) {
            pressed = true
            onPressed()
            pressed = false
            return true
        }
        return false
    }

    fun tooltip(text: String) {
        tooltipText = text
    }

    fun disabledTooltip(reason: String) {
        disabledReason = reason
        if (!enabled) tooltipText = reason
    }

    private companion object {
        const val PRESS_MS = Durations.FAST
    }
}
