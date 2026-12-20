package dev.ilgax.venus.client.ui

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import org.slf4j.LoggerFactory

/**
 * F7 opens the control gallery in a development run (`runClient`). Release jars leave the gallery
 * package out, so it is looked up by name and the key is never listened for outside development.
 */
object DevGallery {
    private const val SCREEN = "dev.ilgax.venus.client.ui.gallery.GalleryScreen"
    private val LOGGER = LoggerFactory.getLogger("venus")
    private var held = false

    fun register() {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment) return
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            val down = InputConstants.isKeyDown(InputConstants.KEY_F7)
            if (down && !held) open(client)
            held = down
        }
    }

    private fun open(client: Minecraft) {
        val screen =
            runCatching { Class.forName(SCREEN).getDeclaredConstructor().newInstance() as Screen }
                .onFailure { LOGGER.warn("Venus could not open the gallery", it) }
                .getOrNull() ?: return
        client.gui.setScreen(screen)
    }
}
