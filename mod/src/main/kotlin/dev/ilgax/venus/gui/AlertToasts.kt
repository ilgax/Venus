package dev.ilgax.venus.gui

import dev.ilgax.venus.keybind.PanelKeybind
import dev.ilgax.venus.state.AlertKind
import dev.ilgax.venus.state.AlertNotice
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.toasts.SystemToast
import net.minecraft.network.chat.Component

/** The in-game toasts for alerts while the panel is closed. One per kind, so a newer one replaces the older. */
object AlertToasts {
    private val ids = AlertKind.entries.associateWith { SystemToast.SystemToastId(8_000L) }

    fun show(notice: AlertNotice) {
        val minecraft = Minecraft.getInstance()
        minecraft.execute {
            SystemToast.addOrUpdate(
                minecraft.gui.toastManager(),
                ids.getValue(notice.kind),
                Component.literal(notice.title),
                Component.literal("${notice.message} Press ${PanelKeybind.keyName()}."),
            )
        }
    }
}
