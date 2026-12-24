package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.BACKUP_ITEM_CONFIG
import dev.ilgax.venus.protocol.BACKUP_ITEM_FILE
import dev.ilgax.venus.protocol.BACKUP_ITEM_WORLD
import dev.ilgax.venus.protocol.BackupActionPacket
import dev.ilgax.venus.protocol.BackupRestoreInfoPacket
import dev.ilgax.venus.protocol.BackupRestorePreviewPacket
import dev.ilgax.venus.protocol.BackupResultPacket
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.BackupSettingsSavePacket
import dev.ilgax.venus.protocol.BackupStatusGetPacket
import dev.ilgax.venus.protocol.BackupStatusPacket
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_ACTION_COMMAND
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventHistoryGetPacket
import dev.ilgax.venus.protocol.EventHistoryPacket
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventRuleActionPacket
import dev.ilgax.venus.protocol.EventRuleSavePacket
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.RESTORE_DONE
import dev.ilgax.venus.protocol.RESTORE_FAILED
import dev.ilgax.venus.protocol.RESTORE_PENDING
import dev.ilgax.venus.protocol.RESTORE_PREPARING
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.zip.ZipFile
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackendBackupsHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val player = BackendPlayer(UUID.randomUUID(), "Admin")
    private val sent = mutableListOf<String>()
    private val commands = mutableListOf<String>()
    private val later = mutableListOf<() -> Unit>()
    private var now = 1_800_000_000_000L
    private var config = BackendConfig(files = BackendFileConfig(reservedFreeBytes = 0))
    private lateinit var server: Path
    private lateinit var platform: BackendPlatform
    private lateinit var handler: BackendBackupsHandler

    @BeforeTest
    fun setup() {
        server = createTempDirectory("venus-backup-server")
        val data = createTempDirectory("venus-backup-data")
        file("world/level.dat", "level")
        file("world/region/r.0.0.mca", "region")
        file("world/session.lock", "lock")
        file("world_nether/level.dat", "nether")
        file("server.properties", "motd=hi")
        file("plugins/Foo.jar", "jar")
        file("plugins/Foo/config.yml", "a: 1")
        file("notes.md", "notes")
        file("logs/latest.log", "log")
        file("paper.jar", "jar")
        platform = mockk(relaxed = true)
        every { platform.serverDirectory } returns server
        every { platform.dataDirectory } returns data
        every { platform.config } answers { config }
        every { platform.runServerCommand(any()) } answers {
            commands += firstArg<String>()
            true
        }
        every { platform.sendData(player, any()) } answers {
            sent += secondArg<String>()
            Unit
        }
        every { platform.scheduler } returns
            object : BackendScheduler {
                override fun runLater(
                    delayTicks: Long,
                    task: () -> Unit,
                ): BackendTask {
                    later += task
                    return BackendTask { later.remove(task) }
                }

                override fun runRepeating(
                    delayTicks: Long,
                    periodTicks: Long,
                    task: () -> Unit,
                ) = BackendTask { }
            }
        handler = BackendBackupsHandler(platform, json, { now }) { it.run() }
    }

    private fun file(
        path: String,
        text: String,
    ) {
        val target = server.resolve(path)
        target.parent.createDirectories()
        target.writeText(text)
    }

    private fun status(): BackupStatusPacket {
        handler.handleStatusGet(player, BackupStatusGetPacket("backup_status_get", "s${sent.size}"))
        return json.decodeFromString(sent.last())
    }

    private fun act(
        action: String,
        name: String = "",
    ): BackupResultPacket {
        handler.handleAction(player, BackupActionPacket("backup_action", "a${sent.size}", action, name))
        return json.decodeFromString(sent.last())
    }

    private fun save(settings: BackupSettings): BackupResultPacket {
        handler.handleSettingsSave(player, BackupSettingsSavePacket("backup_settings_save", "set${sent.size}", settings))
        return json.decodeFromString(sent.last())
    }

    private fun runLater() {
        while (later.isNotEmpty()) later.removeAt(0)()
    }

    private fun entries(name: String): Set<String> =
        ZipFile(server.resolve("backups/$name").toFile()).use { zip ->
            zip
                .entries()
                .toList()
                .map {
                    it.name
                }.toSet()
        }

    @Test
    fun `failures are told of, but not a scheduled backup that finds one running`() {
        val failures = mutableListOf<String>()
        handler.onFailure = { failures += it }
        config = config.copy(files = BackendFileConfig(reservedFreeBytes = Long.MAX_VALUE / 2))
        handler.startForEvent("Nightly") { _, _ -> }
        assertTrue(failures.single().startsWith("Not enough free space"))

        config = config.copy(files = BackendFileConfig(reservedFreeBytes = 0))
        save(BackupSettings(listOf("gone")))
        handler.startForEvent("Nightly") { _, _ -> }
        assertEquals(2, failures.size)
    }

    @Test
    fun `the panel is offered what belongs in a backup, worlds and configs picked`() {
        val status = status()
        val kinds = status.items.associate { it.path to it.kind }
        assertEquals(
            mapOf(
                "world" to BACKUP_ITEM_WORLD,
                "world_nether" to BACKUP_ITEM_WORLD,
                "plugins" to BACKUP_ITEM_CONFIG,
                "server.properties" to BACKUP_ITEM_CONFIG,
                "notes.md" to BACKUP_ITEM_FILE,
            ),
            kinds,
        )
        assertEquals(listOf("world", "world_nether", "plugins", "server.properties"), status.settings.selection)
    }

    @Test
    fun `a backup pauses saving, zips the picked files without jars or locks, then saves again`() {
        assertTrue(act("start").success)
        assertEquals(listOf("save-off", "save-all flush"), commands)
        runLater()
        assertEquals(listOf("save-off", "save-all flush", "save-on"), commands)

        val backup = status().backups.single()
        assertEquals("Admin", backup.startedBy)
        assertEquals(
            setOf("plugins/Foo/config.yml", "server.properties", "world/level.dat", "world/region/r.0.0.mca", "world_nether/level.dat"),
            entries(backup.name),
        )
        assertEquals(5, backup.files)
        assertFalse(server.resolve("backups/${backup.name}.part").exists())
        // Files shows the folder read-only.
        assertEquals(BackendFileRootMode.READ_ONLY, config.fileRoots().single { it.id == "backups" }.mode)
    }

    @Test
    fun `the panel's picks are used, and jars only when asked`() {
        assertTrue(save(BackupSettings(listOf("plugins", "notes.md"), includeJars = true)).success)
        assertFalse(save(BackupSettings(emptyList())).success)
        assertFalse(save(BackupSettings(listOf("../etc"))).success)
        act("start")
        val name = status().backups.single().name
        assertEquals(setOf("notes.md", "plugins/Foo.jar", "plugins/Foo/config.yml"), entries(name))
        assertEquals(listOf("plugins", "notes.md"), status().settings.selection)
    }

    @Test
    fun `old backups are pruned to the count, except kept ones`() {
        save(BackupSettings(listOf("server.properties"), keep = 2))
        repeat(2) {
            act("start")
            now += 60_000
        }
        val oldest = status().backups.last().name
        assertTrue(act("keep", oldest).success)
        repeat(2) {
            act("start")
            now += 60_000
        }
        val names = status().backups.map { it.name }
        assertEquals(3, names.size)
        assertTrue(oldest in names)
        assertTrue(status().backups.single { it.name == oldest }.kept)

        assertTrue(act("delete", oldest).success)
        assertFalse(act("delete", "../server.properties").success)
        assertEquals(2, status().total)
    }

    @Test
    fun `a backup that would eat the reserve is refused and saving comes back`() {
        config = config.copy(files = BackendFileConfig(reservedFreeBytes = Long.MAX_VALUE / 2))
        assertTrue(act("start").success)
        runLater()
        assertEquals("save-on", commands.last())
        val status = status()
        assertTrue(status.backups.isEmpty())
        assertTrue(status.lastFailure!!.contains("Not enough free space"))
    }

    @Test
    fun `an event rule waits for the backup and passes on its name`() {
        val events = BackendEventsHandler(platform, json, backups = handler)
        val rule =
            EventRule(
                "",
                "Nightly",
                true,
                EventTrigger("player_join"),
                listOf(EventAction(EVENT_ACTION_BACKUP), EventAction(EVENT_ACTION_COMMAND, "say saved {backup}")),
            )
        events.handleSave(player, EventRuleSavePacket("event_rule_save", "save", rule))
        val id = json.decodeFromString<EventResultPacket>(sent.last()).ruleId!!
        events.handleAction(player, EventRuleActionPacket("event_rule_action", "run", "run", id))
        runLater()

        val name = status().backups.single().name
        assertEquals("say saved $name", commands.last())
        events.handleHistoryGet(player, EventHistoryGetPacket("event_history_get", "h"))
        assertEquals(
            true,
            json
                .decodeFromString<EventHistoryPacket>(sent.last())
                .runs
                .single()
                .success,
        )
        assertTrue(Files.exists(server.resolve("backups/$name")))
    }

    // ---- Restoring ----

    private fun aBackup(): String {
        act("start")
        runLater()
        now += 60_000
        return status().backups.first().name
    }

    private fun preview(name: String): BackupRestoreInfoPacket {
        handler.handleRestorePreview(player, BackupRestorePreviewPacket("backup_restore_preview", "p${sent.size}", name))
        runLater()
        return json.decodeFromString(sent.last())
    }

    private fun applyRestore() = RestoreApplier(platform.dataDirectory, silentLogger).run()

    @Test
    fun `the preview says what a backup would replace`() {
        val info = preview(aBackup())

        assertTrue(info.success)
        assertEquals(listOf("world", "world_nether"), info.worlds)
        assertEquals(listOf("plugins"), info.folders)
        assertEquals(listOf("server.properties"), info.files)
    }

    @Test
    fun `a restore makes a safety backup, keeps both and happens at the next start`() {
        val name = aBackup()
        save(BackupSettings(selection = listOf("world"), keep = 1))
        file("server.properties", "motd=changed")

        assertTrue(act("restore", name).success)
        assertEquals(RESTORE_PREPARING, status().restore?.state)
        runLater()

        val pending = assertNotNull(status().restore)
        assertEquals(RESTORE_PENDING, pending.state)
        assertEquals("Admin", pending.requestedBy)
        assertTrue("plugins/Foo.jar" in entries(pending.safetyBackup))
        assertFalse(act("restore", name).success)
        assertFalse(act("delete", name).success)
        assertFalse(act("delete", pending.safetyBackup).success)
        // Keep 1: neither of the two the restore needs is pruned by newer backups.
        aBackup()
        aBackup()
        val left = status().backups.map { it.name }
        assertTrue(name in left && pending.safetyBackup in left, left.toString())
        // Nothing has been touched yet.
        assertEquals("motd=changed", server.resolve("server.properties").readText())

        applyRestore()
        handler = BackendBackupsHandler(platform, json, { now }) { it.run() }
        assertEquals("motd=hi", server.resolve("server.properties").readText())
        assertEquals("jar", server.resolve("plugins/Foo.jar").readText())
        assertEquals(RESTORE_DONE, status().restore?.state)
        val activity = BackendActivityLog(platform, json, worker = { it.run() })
        handler.restores.logOutcome(activity)
        handler.restores.logOutcome(activity)
        var lines = emptyList<String>()
        activity.query(null, null, emptySet(), 10) { page -> lines = page.entries.map { "${it.actor}: ${it.summary}" } }
        assertEquals(listOf("Admin: restored from $name at server start"), lines)
        assertTrue(act("restore_dismiss").success)
        assertNull(status().restore)
    }

    @Test
    fun `cancel calls the restore off and unpins its backups`() {
        val name = aBackup()
        act("restore", name)
        runLater()

        assertTrue(act("restore_cancel").success)
        assertNull(status().restore)
        assertTrue(act("delete", name).success)
        assertFalse(act("restore_cancel").success)
        applyRestore()
        assertEquals("motd=hi", server.resolve("server.properties").readText())
    }

    @Test
    fun `cancel while preparing schedules nothing`() {
        act("restore", aBackup())
        act("restore_cancel")
        runLater()

        assertNull(status().restore)
    }

    @Test
    fun `a damaged backup is refused before any safety backup`() {
        val name = aBackup()
        server.resolve("backups/$name").toFile().writeBytes(ByteArray(40))
        act("restore", name)
        runLater()

        val restore = assertNotNull(status().restore)
        assertEquals(RESTORE_FAILED, restore.state)
        assertEquals(1, status().backups.size)
        assertFalse(preview(name).success)
    }

    @Test
    fun `nothing is scheduled when the safety backup fails`() {
        val name = aBackup()
        config = BackendConfig(files = BackendFileConfig(reservedFreeBytes = Long.MAX_VALUE / 2))
        act("restore", name)
        runLater()

        val restore = assertNotNull(status().restore)
        assertEquals(RESTORE_FAILED, restore.state)
        assertTrue("safety backup failed" in restore.message, restore.message)
        assertFalse(
            platform.dataDirectory
                .resolve("restore.json")
                .toFile()
                .readText()
                .contains("\"phase\""),
        )
    }
}
