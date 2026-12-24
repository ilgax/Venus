package dev.ilgax.venus

import dev.ilgax.venus.backend.BackendLogger
import dev.ilgax.venus.backend.RestoreApplier
import io.papermc.paper.plugin.bootstrap.BootstrapContext
import io.papermc.paper.plugin.bootstrap.PluginBootstrap

/**
 * Runs while Paper sets up its registries: before it reads server.properties, the world, the player lists
 * or any config, so a scheduled restore can replace them. Plugin jars are loaded by then and aren't restored.
 */
class VenusBootstrap : PluginBootstrap {
    override fun bootstrap(context: BootstrapContext) {
        val logger = context.logger
        RestoreApplier(
            context.dataDirectory,
            object : BackendLogger {
                override fun info(message: String) = logger.info(message)

                override fun warning(message: String) = logger.warn(message)

                override fun warning(
                    message: String,
                    error: Throwable,
                ) = logger.warn(message, error)
            },
        ).run()
    }
}
