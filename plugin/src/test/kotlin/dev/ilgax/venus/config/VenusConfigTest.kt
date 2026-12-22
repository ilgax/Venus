package dev.ilgax.venus.config

import dev.ilgax.venus.backend.BackendConfig
import dev.ilgax.venus.backend.BackendEventConfig
import dev.ilgax.venus.backend.BackendEventWebConfig
import dev.ilgax.venus.backend.BackendFileRoot
import dev.ilgax.venus.backend.BackendFileRootMode
import dev.ilgax.venus.protocol.EventLimits
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.FileConfiguration
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.util.logging.Logger
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class VenusConfigTest {
    @Test
    fun `load correctly applies defaults when config is empty`() {
        val plugin = mockk<JavaPlugin>(relaxed = true)
        val config = mockk<FileConfiguration>(relaxed = true)

        every { plugin.config } returns config
        every { plugin.logger } returns Logger.getAnonymousLogger()
        every { config.getInt("max_users", any()) } returns 1
        every { config.getInt("auth_timeout_seconds", any()) } returns 60

        VenusConfig.load(plugin)

        verify { plugin.saveDefaultConfig() }
        verify { plugin.reloadConfig() }

        assertEquals(1, VenusConfig.maxUsers)
        assertEquals(60, VenusConfig.authTimeoutSeconds)
    }

    @Test
    fun `load applies custom values from config`() {
        val plugin = mockk<JavaPlugin>(relaxed = true)
        val config = mockk<FileConfiguration>(relaxed = true)

        every { plugin.config } returns config
        every { plugin.logger } returns Logger.getAnonymousLogger()
        every { config.getInt("max_users", any()) } returns 5
        every { config.getInt("auth_timeout_seconds", any()) } returns 120

        VenusConfig.load(plugin)

        assertEquals(5, VenusConfig.maxUsers)
        assertEquals(120, VenusConfig.authTimeoutSeconds)
    }

    @Test
    fun `load falls back for invalid values`() {
        val plugin = mockk<JavaPlugin>(relaxed = true)
        val config = mockk<FileConfiguration>(relaxed = true)

        every { plugin.config } returns config
        every { plugin.logger } returns Logger.getAnonymousLogger()
        every { config.getInt("max_users", any()) } returns 0
        every { config.getInt("auth_timeout_seconds", any()) } returns -1

        VenusConfig.load(plugin)

        assertEquals(1, VenusConfig.maxUsers)
        assertEquals(60, VenusConfig.authTimeoutSeconds)
    }

    @Test
    fun `V29 load falls back for values above backend limits`() {
        val plugin = mockk<JavaPlugin>(relaxed = true)
        val config = mockk<FileConfiguration>(relaxed = true)
        every { plugin.config } returns config
        every { plugin.logger } returns Logger.getAnonymousLogger()
        every { config.getInt("max_users", any()) } returns BackendConfig.MAX_USERS_LIMIT + 1
        every { config.getInt("auth_timeout_seconds", any()) } returns BackendConfig.MAX_AUTH_TIMEOUT_LIMIT + 1

        VenusConfig.load(plugin)

        assertEquals(BackendConfig.DEFAULT_MAX_USERS, VenusConfig.maxUsers)
        assertEquals(BackendConfig.DEFAULT_AUTH_TIMEOUT_SECONDS, VenusConfig.authTimeoutSeconds)
    }

    @Test
    fun `load parses configured file roots`() {
        val plugin = mockk<JavaPlugin>(relaxed = true)
        val config = mockk<FileConfiguration>(relaxed = true)
        val files = mockk<ConfigurationSection>()
        val roots = mockk<ConfigurationSection>()
        val root = mockk<ConfigurationSection>()
        every { plugin.config } returns config
        every { plugin.logger } returns Logger.getAnonymousLogger()
        every { config.getInt("max_users", any()) } returns 1
        every { config.getInt("auth_timeout_seconds", any()) } returns 60
        every { config.getConfigurationSection("files") } returns files
        every { files.getConfigurationSection("roots") } returns roots
        every { roots.getKeys(false) } returns setOf("configs")
        every { roots.getConfigurationSection("configs") } returns root
        every { root.getString("path") } returns "config"
        every { root.getString("label", "configs") } returns "Server Config"
        every { root.getString("mode", "read_only") } returns "read_write"
        every { files.getLong("reserved_free_bytes", any()) } returns 1234
        every { files.getInt("max_concurrent_transfers", any()) } returns 3
        every { files.getInt("idle_timeout_seconds", any()) } returns 45
        every { files.getBoolean("client_setup", any()) } returns false

        VenusConfig.load(plugin)

        assertEquals(1, VenusConfig.files.roots.size)
        assertEquals(
            BackendFileRootMode.READ_WRITE,
            VenusConfig.files.roots
                .single()
                .mode,
        )
        assertEquals(1234, VenusConfig.files.reservedFreeBytes)
        assertEquals(3, VenusConfig.files.maxConcurrentTransfers)
        assertEquals(45, VenusConfig.files.idleTimeoutSeconds)
        assertEquals(false, VenusConfig.files.clientSetup)
    }

    @Test
    fun `saveRoots rewrites only the roots and keeps hand edits made since the last load`() {
        val dataFolder = createTempDirectory("venus-paper-config").toFile()
        val file = File(dataFolder, "config.yml")
        file.writeText(
            """
            # Venus settings
            max_users: 4
            files:
              idle_timeout_seconds: 45
              roots:
                old:
                  label: Old
                  path: old
                hand:
                  label: Hand
                  path: logs
                  mode: read_write
            """.trimIndent() + "\n",
        )
        val plugin = mockk<JavaPlugin>(relaxed = true)
        every { plugin.dataFolder } returns dataFolder
        every { plugin.logger } returns Logger.getAnonymousLogger()
        val added = BackendFileRoot("cfg", "Config", "config", BackendFileRootMode.READ_ONLY)

        var seen = emptyList<BackendFileRoot>()
        val saved = VenusConfig.saveRoots(plugin) { onDisk -> (onDisk.filter { it.id != "old" } + added).also { seen = onDisk } }
        val reloaded = YamlConfiguration.loadConfiguration(file)

        assertEquals(listOf("old", "hand"), seen.map { it.id })
        assertEquals(listOf("hand", "cfg"), saved.map { it.id })
        assertEquals(setOf("hand", "cfg"), reloaded.getConfigurationSection("files.roots")!!.getKeys(false))
        assertEquals("read_write", reloaded.getString("files.roots.hand.mode"))
        assertEquals("config", reloaded.getString("files.roots.cfg.path"))
        assertEquals(4, reloaded.getInt("max_users"))
        assertEquals(45, reloaded.getInt("files.idle_timeout_seconds"))
        assertEquals(saved, VenusConfig.files.roots)
    }

    @Test
    fun `saveRoots fails and leaves the file alone when it is not valid YAML`() {
        val dataFolder = createTempDirectory("venus-paper-config").toFile()
        val file = File(dataFolder, "config.yml")
        file.writeText("files:\n  roots: [unclosed\n")
        val plugin = mockk<JavaPlugin>(relaxed = true)
        every { plugin.dataFolder } returns dataFolder

        assertFailsWith<Exception> { VenusConfig.saveRoots(plugin) { it } }
        assertEquals("files:\n  roots: [unclosed\n", file.readText())
    }

    private fun eventsFrom(yaml: String): BackendEventConfig {
        val plugin = mockk<JavaPlugin>(relaxed = true)
        every { plugin.config } returns YamlConfiguration().apply { loadFromString(yaml) }
        every { plugin.logger } returns Logger.getAnonymousLogger()
        VenusConfig.load(plugin)
        return VenusConfig.events
    }

    @Test
    fun `event limits and web settings load`() {
        val events =
            eventsFrom(
                """
                events:
                  limits:
                    blocks: 200
                    steps: 500000
                    depth: many
                    rules: 0
                  web:
                    port: 8765
                    address: 0.0.0.0
                    token: 1234567890123456
                """.trimIndent(),
            )

        assertEquals(200, events.limits.blocks)
        assertEquals(EventLimits.HARD.steps, events.limits.steps)
        assertEquals(EventLimits().depth, events.limits.depth)
        assertEquals(EventLimits().rules, events.limits.rules)
        assertEquals(BackendEventWebConfig(8765, "0.0.0.0", "1234567890123456"), events.web)
    }

    @Test
    fun `a bad web port leaves web requests off`() {
        assertEquals(BackendEventWebConfig(), eventsFrom("events:\n  web:\n    port: soon\n").web)
    }

    @Test
    fun `old configs and the shipped config use the event defaults`() {
        val shipped = javaClass.getResource("/config.yml")!!.readText()

        listOf("events:\n  webhooks: {}\n", shipped).forEach { yaml ->
            val events = eventsFrom(yaml)
            assertEquals(EventLimits(), events.limits)
            assertEquals(BackendEventWebConfig(), events.web)
        }
    }
}
