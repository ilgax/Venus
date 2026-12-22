package dev.ilgax.venus.config

import dev.ilgax.venus.backend.BackendEventWebConfig
import dev.ilgax.venus.backend.BackendFileRoot
import dev.ilgax.venus.backend.BackendFileRootMode
import dev.ilgax.venus.protocol.EventLimits
import org.junit.Test
import org.slf4j.Logger
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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

    @Test
    fun `saved roots replace the roots block and keep the rest of the file`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        dataFolder.resolve("config.yml").writeText(
            """
            max_users: 3
            files:
              reserved_free_bytes: 1234
              roots:
                old:
                  label: Old
                  path: old

                stale:
                  path: stale
              idle_timeout_seconds: 45
            # trailing comment
            auth_timeout_seconds: 90
            """.trimIndent() + "\n",
        )
        val config = FabricVenusConfig(dataFolder, logger())
        config.load()
        val roots =
            listOf(
                BackendFileRoot("server", "Ilgaz's server", ".", BackendFileRootMode.READ_ONLY),
                BackendFileRoot("cfg", "Config", "C:\\mc\\config", BackendFileRootMode.READ_WRITE),
            )

        config.saveRoots { roots }
        val reloaded = FabricVenusConfig(dataFolder, logger()).load()

        assertEquals(roots, config.backendConfig.files.roots)
        assertEquals(roots, reloaded.files.roots)
        assertEquals(3, reloaded.maxUsers)
        assertEquals(90, reloaded.authTimeoutSeconds)
        assertEquals(1234, reloaded.files.reservedFreeBytes)
        assertEquals(45, reloaded.files.idleTimeoutSeconds)
        assertTrue(dataFolder.resolve("config.yml").readText().contains("# trailing comment"))
    }

    @Test
    fun `saved roots are added to configs without a roots block and can be cleared`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        dataFolder.resolve("config.yml").writeText("max_users: 1\nfiles:\n  client_setup: false\n")
        val config = FabricVenusConfig(dataFolder, logger())
        assertFalse(config.load().files.clientSetup)
        val root = BackendFileRoot("logs", "Logs", "logs", BackendFileRootMode.READ_ONLY)

        config.saveRoots { listOf(root) }
        assertEquals(listOf(root), FabricVenusConfig(dataFolder, logger()).load().files.roots)

        config.saveRoots { emptyList() }
        val cleared = FabricVenusConfig(dataFolder, logger()).load().files
        assertEquals(emptyList(), cleared.roots)
        assertFalse(cleared.clientSetup)
    }

    @Test
    fun `saving roots keeps roots added by hand since the last load`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        val file = dataFolder.resolve("config.yml")
        file.writeText("max_users: 1\nfiles:\n  roots:\n    logs:\n      label: Logs\n      path: logs\n")
        val config = FabricVenusConfig(dataFolder, logger())
        config.load()
        file.writeText(file.readText() + "    cfg:\n      label: Config\n      path: config\n      mode: read_write\nmax_users: 2\n")
        val added = BackendFileRoot("world", "World", "world", BackendFileRootMode.READ_ONLY)

        var seen = emptyList<BackendFileRoot>()
        config.saveRoots { onDisk -> (onDisk + added).also { seen = onDisk } }
        val reloaded = FabricVenusConfig(dataFolder, logger()).load()

        assertEquals(listOf("logs", "cfg"), seen.map { it.id })
        assertEquals(listOf("logs", "cfg", "world"), reloaded.files.roots.map { it.id })
        assertEquals(BackendFileRootMode.READ_WRITE, reloaded.files.roots[1].mode)
        assertEquals(
            listOf("logs", "cfg", "world"),
            config.backendConfig.files.roots
                .map { it.id },
        )
    }

    @Test
    fun `comments are cut only at a hash outside quotes`() {
        assertEquals("path: 'a#b'", FabricVenusConfig.stripComment("path: 'a#b' # note").trimEnd())
        assertEquals("label: Room#2", FabricVenusConfig.stripComment("label: Room#2"))
        assertEquals("label: \"it's #1\"", FabricVenusConfig.stripComment("label: \"it's #1\"   # quoted").trimEnd())
        assertEquals("label: 'it''s #1'", FabricVenusConfig.stripComment("label: 'it''s #1'"))
        assertEquals("", FabricVenusConfig.stripComment("# whole line"))
    }

    @Test
    fun `labels and paths with a hash survive a save and reload`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        dataFolder.resolve("config.yml").writeText("max_users: 1\nfiles:\n  roots: {}\n")
        val config = FabricVenusConfig(dataFolder, logger())
        config.load()
        val root = BackendFileRoot("maps", "Maps #1", "maps#old", BackendFileRootMode.READ_ONLY)

        config.saveRoots { listOf(root) }

        assertEquals(listOf(root), FabricVenusConfig(dataFolder, logger()).load().files.roots)
    }

    @Test
    fun `event webhooks parse and skip invalid entries`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        dataFolder.resolve("config.yml").writeText(
            """
            max_users: 1
            events:
              webhooks:
                staff: https://discord.com/api/webhooks/1/abc
                log: 'https://example.com/hook?a=1'
                bad name: https://example.com
                ftp: ftp://example.com
            addons:
              install: true
            """.trimIndent() + "\n",
        )

        val loaded = FabricVenusConfig(dataFolder, logger()).load().events

        assertEquals(
            mapOf("staff" to "https://discord.com/api/webhooks/1/abc", "log" to "https://example.com/hook?a=1"),
            loaded.webhooks,
        )
    }

    @Test
    fun `default config has no webhooks`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        val loaded = FabricVenusConfig(dataFolder, logger()).load()

        assertTrue(loaded.events.webhooks.isEmpty())
        assertTrue(dataFolder.resolve("config.yml").readText().contains("events:"))
    }

    @Test
    fun `backups directory parses and defaults to backups`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        assertEquals("backups", FabricVenusConfig(dataFolder, logger()).load().backups.directory)
        dataFolder.resolve("config.yml").writeText("max_users: 1\nbackups:\n  directory: 'D:/mc backups' # elsewhere\n")
        assertEquals("D:/mc backups", FabricVenusConfig(dataFolder, logger()).load().backups.directory)
    }

    @Test
    fun `event limits and web settings parse`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        dataFolder.resolve("config.yml").writeText(
            """
            events:
              limits:
                blocks: 200 # more
                steps: 500000
                depth: many
                rules: 0
              web:
                port: 8765
                address: 0.0.0.0
                token: 'secret#with # signs'
              webhooks:
                staff: https://example.com/hook
            """.trimIndent() + "\n",
        )

        val events = FabricVenusConfig(dataFolder, logger()).load().events

        assertEquals(200, events.limits.blocks)
        assertEquals(EventLimits.HARD.steps, events.limits.steps)
        assertEquals(EventLimits().depth, events.limits.depth)
        assertEquals(EventLimits().rules, events.limits.rules)
        assertEquals(BackendEventWebConfig(8765, "0.0.0.0", "secret#with # signs"), events.web)
        assertEquals(mapOf("staff" to "https://example.com/hook"), events.webhooks)
    }

    @Test
    fun `a bad web port leaves web requests off`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        dataFolder.resolve("config.yml").writeText("events:\n  web:\n    port: 70000\n")

        assertEquals(BackendEventWebConfig(), FabricVenusConfig(dataFolder, logger()).load().events.web)
    }

    @Test
    fun `configs without the new keys and the default config use the defaults`() {
        val old = createTempDirectory("venus-fabric-config").toFile()
        old.resolve("config.yml").writeText("events:\n  webhooks: {}\n")
        val fresh = createTempDirectory("venus-fabric-config").toFile()

        listOf(old, fresh).forEach { folder ->
            val events = FabricVenusConfig(folder, logger()).load().events
            assertEquals(EventLimits(), events.limits)
            assertEquals(BackendEventWebConfig(), events.web)
        }
        val text = fresh.resolve("config.yml").readText()
        assertTrue(text.contains("  limits:\n    blocks: 128\n"))
        assertTrue(text.contains("curl -X POST"))
    }

    @Test
    fun `saving roots leaves the event sections alone`() {
        val dataFolder = createTempDirectory("venus-fabric-config").toFile()
        val config = FabricVenusConfig(dataFolder, logger())
        config.load()
        val file = dataFolder.resolve("config.yml")
        val before = file.readText().substringAfter("events:").substringBefore("backups:")

        config.saveRoots { listOf(BackendFileRoot("cfg", "Config", "config", BackendFileRootMode.READ_ONLY)) }

        assertEquals(before, file.readText().substringAfter("events:").substringBefore("backups:"))
    }

    private fun logger(): Logger = org.slf4j.helpers.NOPLogger.NOP_LOGGER
}
