package dev.ilgax.venus

import dev.ilgax.venus.backend.BackendLogger
import dev.ilgax.venus.backend.RestoreApplier
import net.fabricmc.api.EnvType
import net.fabricmc.loader.api.FabricLoader
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint
import org.slf4j.LoggerFactory

/**
 * Runs on a dedicated server before the game's main method and every mod's initializer, so a scheduled
 * restore can replace the worlds, server.properties, the player lists and configs before they are read.
 * Mod jars are loaded by then and aren't restored. No Minecraft classes may be used here.
 */
class VenusRestorePreLaunch : PreLaunchEntrypoint {
    override fun onPreLaunch() {
        val loader = FabricLoader.getInstance()
        if (loader.environmentType != EnvType.SERVER) return
        val logger = LoggerFactory.getLogger("Venus")
        RestoreApplier(
            loader.configDir.resolve("venus"),
            object : BackendLogger {
                override fun info(message: String) = logger.info(message)

                override fun warning(message: String) = logger.warn(message)

                override fun warning(
                    message: String,
                    error: Throwable,
                ) = logger.warn(message, error)
            },
            loader.gameDir.toAbsolutePath().normalize(),
        ).run()
    }
}
