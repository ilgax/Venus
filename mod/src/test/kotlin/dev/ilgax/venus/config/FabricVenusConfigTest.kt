package dev.ilgax.venus.config

import dev.ilgax.venus.backend.BackendFileRoot
import dev.ilgax.venus.backend.BackendFileRootMode
import org.junit.Test
import org.slf4j.Logger
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class FabricVenusConfigTest {
    @Test
    fun `load creates default server config without UI state`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        val loaded = FabricVenusConfig(dataFolder, logger()).load()
        val text = dataFolder.resolve("config.yml").readText()

        assertEquals(1, loaded.maxUsers)
        assertEquals(60, loaded.authTimeoutSeconds)
        assertFalse(text.contains("background_opacity"))
        assertFalse(text.contains("compact_mode"))
    }

    @Test
    fun `load applies custom server config values`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        dataFolder.resolve("config.yml").writeText(
            """
            max_users: 5
            auth_timeout_seconds: 120
            """.trimIndent() + "\n",
        )

        val loaded = FabricVenusConfig(dataFolder, logger()).load()

        assertEquals(5, loaded.maxUsers)
        assertEquals(120, loaded.authTimeoutSeconds)
    }

    @Test
    fun `load falls back for invalid server config values`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        dataFolder.resolve("config.yml").writeText(
            """
            max_users: 0
            auth_timeout_seconds: -1
            """.trimIndent() + "\n",
        )

        val loaded = FabricVenusConfig(dataFolder, logger()).load()

        assertEquals(1, loaded.maxUsers)
        assertEquals(60, loaded.authTimeoutSeconds)
    }

    @Test
    fun `load clamps values above backend limits instead of failing`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        dataFolder.resolve("config.yml").writeText(
            """
            max_users: 5000
            auth_timeout_seconds: 99999
            """.trimIndent() + "\n",
        )

        val loaded = FabricVenusConfig(dataFolder, logger()).load()

        assertEquals(1, loaded.maxUsers)
        assertEquals(60, loaded.authTimeoutSeconds)
    }

    @Test
    fun `file roots parse`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        dataFolder.resolve("config.yml").writeText(
            """
            max_users: 1
            files:
              reserved_free_bytes: 1234
              max_concurrent_transfers: 3
              idle_timeout_seconds: 45
              roots:
                configs:
                  label: Server Config
                  path: config
                  mode: read_write
                logs:
                  label: Logs
                  path: logs
                  mode: read_only
                broken:
                  path: x
                  mode: delete_everything
            """.trimIndent() + "\n",
        )

        val loaded = FabricVenusConfig(dataFolder, logger()).load().files

        assertEquals(listOf("configs", "logs"), loaded.roots.map { it.id })
        assertEquals(BackendFileRoot("configs", "Server Config", "config", BackendFileRootMode.READ_WRITE), loaded.roots.first())
        assertEquals(1234, loaded.reservedFreeBytes)
        assertEquals(3, loaded.maxConcurrentTransfers)
        assertEquals(45, loaded.idleTimeoutSeconds)
    }

    private fun logger(): Logger = org.slf4j.helpers.NOPLogger.NOP_LOGGER
}
