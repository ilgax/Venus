package dev.ilgax.venus.gui

import dev.ilgax.venus.client.ui.ModularVenusScreen
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.toasts.SystemToast
import net.minecraft.network.chat.Component

object AuthToasts {
    private val AUTH_SUCCESS = SystemToast.SystemToastId(5_000L)
    private val AUTH_FAILURE = SystemToast.SystemToastId(7_000L)

    fun success() {
        show(AUTH_SUCCESS, "Venus auth succeeded", "Session ready.")
    }

    fun failure(reason: String) {
        show(AUTH_FAILURE, "Venus auth failed", reason)
    }

    /** A server key waits for the player: a new server, or a changed key when [changed]. */
    fun trustNeeded(changed: Boolean) {
        if (changed) {
            show(AUTH_FAILURE, "Venus: this server's key changed", "Open the Venus panel to compare it before trusting it.")
        } else {
            show(AUTH_FAILURE, "Venus: new server", "Open the Venus panel to check its key and trust it.")
        }
    }

    /** Takes down toasts still up from before the panel opened: they cover its status pill and close button. */
    fun dismiss() {
        val toasts = Minecraft.getInstance().gui.toastManager()
        SystemToast.forceHide(toasts, AUTH_SUCCESS)
        SystemToast.forceHide(toasts, AUTH_FAILURE)
    }

    private fun show(
        id: SystemToast.SystemToastId,
        title: String,
        message: String,
    ) {
        val minecraft = Minecraft.getInstance()
        minecraft.execute {
            // The open panel says all of this itself.
            if (minecraft.gui.screen() is ModularVenusScreen) return@execute
            SystemToast.addOrUpdate(
                minecraft.gui.toastManager(),
                id,
                Component.literal(title),
                Component.literal(message),
            )
        }
    }
}
