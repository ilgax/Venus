package dev.ilgax.venus.client.ui.page.backups

import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.compose.switch
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.protocol.BackupItem
import dev.ilgax.venus.protocol.BackupResultPacket
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.backupSettingsProblem
import dev.ilgax.venus.state.BackupStatusView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupsPageTest {
    private val made = mutableListOf<BackupsHarness>()

    private fun harness(
        status: dev.ilgax.venus.protocol.BackupStatusPacket? =
            backupStatus(listOf(backupEntry("a.zip"), backupEntry("b.zip", kept = true))),
        width: Int = 560,
        height: Int = 340,
        active: Boolean = true,
    ) = BackupsHarness(status, width, height, active).also { made += it }

    @AfterTest
    fun tearDown() = made.forEach(BackupsHarness::dispose)

    // ---- Requests and states ----

    @Test
    fun `an active session asks for the status and keeps asking`() {
        val h = harness(status = null)
        assertEquals(1, h.statusRequests)
        h.advance(5_000)
        assertEquals(1, h.statusRequests)
        h.advance(11_000)
        assertEquals(2, h.statusRequests)
        h.state.onEnter()
        assertEquals(3, h.statusRequests)
    }

    @Test
    fun `it asks more often while a backup runs`() {
        val h = harness(backupStatus(active = backupRun()))
        assertEquals(1, h.statusRequests)
        h.advance(2_500)
        assertEquals(2, h.statusRequests)
    }

    @Test
    fun `without a session nothing is requested and it asks to authenticate`() {
        val h = harness(status = null, active = false)
        assertEquals(BackupsView.INACTIVE, h.state.view)
        assertEquals(0, h.statusRequests)
        assertEquals(emptyList<String>(), h.draw().empties)
        assertNull(h.field(BackupsFields.KEEP))
        assertFalse(h.hasButton("Refresh"))
    }

    @Test
    fun `losing the session asks again when it returns`() {
        val h = harness()
        h.session.active = false
        h.frame()
        assertEquals(BackupsView.READY, h.state.view)
        h.session.active = true
        h.frame()
        assertEquals(2, h.statusRequests)
    }

    @Test
    fun `a server without backups says so and asks nothing`() {
        val h = harness(status = null)
        h.session.supported = false
        h.frame()
        assertEquals(BackupsView.UNSUPPORTED, h.state.view)
        assertEquals(listOf("This server's Venus doesn't have Backups"), h.draw().empties)
        assertEquals(1, h.statusRequests)
        h.advance(60_000)
        assertEquals(1, h.statusRequests)
    }

    @Test
    fun `waiting for the first status shows the header only, then says the server did not answer`() {
        val h = harness(status = null)
        assertEquals(BackupsView.LOADING, h.state.view)
        assertTrue(h.hasText("Asking the server..."))
        assertTrue(h.hasButton("Refresh"))
        assertTrue(h.enabled("Refresh"))
        assertFalse(h.enabled("Back up now"))
        assertNull(h.field(BackupsFields.KEEP))
        assertFalse(h.hasText("What goes in"))

        h.advance(6_500)
        assertTrue(h.hasText("The server didn't answer; try Refresh"))
    }

    @Test
    fun `an error from the server replaces the caption`() {
        val h = harness(status = null)
        h.session.status = BackupStatusView("status-1", null, error = "Server said no")
        h.frame()
        assertTrue(h.hasText("Server said no"))
        assertFalse(h.hasText("Asking the server..."))
    }

    @Test
    fun `Refresh asks for the status now`() {
        val h = harness()
        h.click("Refresh")
        assertEquals(2, h.statusRequests)
    }

    // ---- The list ----

    @Test
    fun `the totals and one row per backup`() {
        val h = harness()
        assertTrue(h.hasText("2 backups  ·  6.0 MB  ·  40.0 GB free"))
        assertEquals(2, h.rows().size)
        val first = h.rowTexts()[0]
        assertTrue(first.contains(RunTimes.formatWhen(1_700_000_000_000L)), first)
        assertTrue(first.contains("3.0 MB"), first)
        assertTrue(first.contains("a.zip  ·  by Admin  ·  120 files"), first)
        assertTrue(h.rowTexts()[1].contains("kept"))
        assertEquals(1, h.buttons("Keep").size)
        assertEquals(1, h.buttons("Unkeep").size)
        assertEquals(2, h.buttons("Delete").size)
    }

    @Test
    fun `unreadable files are called out`() {
        val h = harness(backupStatus(listOf(backupEntry("bad.zip", skipped = 4))))
        assertTrue(h.rowTexts()[0].contains("4 unreadable, left out"))
    }

    @Test
    fun `no backups says to make one`() {
        val h = harness(backupStatus())
        assertEquals(0, h.rows().size)
        assertEquals(listOf("No backups yet"), h.draw().empties)
        assertTrue(h.hasButton("Back up now"))
        assertTrue(h.hasText("0 backups  ·  40.0 GB free"))
    }

    @Test
    fun `a long list only composes the rows in view`() {
        val h = harness(backupStatus((1..200).map { backupEntry("b$it.zip") }))
        assertTrue(h.rows().size < 30, "rows ${h.rows().size}")
        assertTrue(h.hasText("200 backups  ·  600.0 MB  ·  40.0 GB free"))
        val before = h.rowTexts().first()
        h.host.input.mouseScrolled(100, 250, -5.0)
        h.frame()
        assertTrue(h.state.list.position > 0)
        assertTrue(
            h.rowTexts().first() != before ||
                h
                    .rows()
                    .first()
                    .bounds.y != 0,
        )
    }

    // ---- What goes in ----

    @Test
    fun `chips show what the server folder holds, lit when picked`() {
        val h = harness()
        for (item in BACKUP_ITEMS) assertTrue(h.hasChip(item.path), item.path)
        assertEquals(setOf("world"), h.state.selection)
    }

    @Test
    fun `an empty server folder says there is nothing to back up`() {
        val h = harness(backupStatus(items = emptyList(), settings = BackupSettings()))
        assertTrue(h.hasText("Nothing in the server folder to back up"))
    }

    @Test
    fun `picking a chip is an unsaved change until it is saved`() {
        val h = harness()
        assertFalse(h.enabled("Save"))
        assertTrue(h.hasText(BackupsModel.HINT))
        h.clickChip("plugins")
        assertEquals(setOf("world", "plugins"), h.state.selection)
        assertTrue(h.state.dirty)
        assertTrue(h.enabled("Save"))
        assertTrue(h.hasText("Unsaved changes"))
        h.clickChip("plugins")
        assertFalse(h.state.dirty)
        assertFalse(h.enabled("Save"))
    }

    @Test
    fun `a pick the server no longer has shows as gone`() {
        val h = harness(backupStatus(settings = BackupSettings(selection = listOf("world", "old_world"))))
        assertTrue(h.hasChip("old_world (gone)"))
        h.clickChip("old_world (gone)")
        assertEquals(setOf("world"), h.state.selection)
        assertTrue(h.state.dirty)
    }

    @Test
    fun `many chips wrap and the ones that do not fit the top half are left out`() {
        val items =
            (1..80).map {
                dev.ilgax.venus.protocol
                    .BackupItem("folder-number-$it", "folder", true)
            }
        val h = harness(backupStatus(items = items, settings = BackupSettings()))
        val shown = items.count { h.hasChip(it.path) }
        assertTrue(shown in 1 until items.size, "shown $shown")
        assertTrue(h.hasChip("folder-number-1"))
        assertFalse(h.hasChip("folder-number-80"))
    }

    @Test
    fun `include jars toggles and counts as a change`() {
        val h = harness()
        h.click(h.all().switch("Include jars"))
        assertTrue(h.state.includeJars)
        assertTrue(h.state.dirty)
        h.click(h.all().switch("Include jars"))
        assertFalse(h.state.dirty)
    }

    // ---- Keep and Cap ----

    @Test
    fun `the number boxes hold the server's settings`() {
        val h = harness(backupStatus(settings = BackupSettings(keep = 7, maxTotalMb = 250)))
        assertEquals("7", h.field(BackupsFields.KEEP)!!.value)
        assertEquals("250", h.field(BackupsFields.CAP)!!.value)
        val none = harness()
        assertEquals("10", none.field(BackupsFields.KEEP)!!.value)
        assertEquals("", none.field(BackupsFields.CAP)!!.value)
    }

    @Test
    fun `typing a number is an unsaved change and Save sends the draft`() {
        val h = harness()
        h.type(BackupsFields.KEEP, "5")
        h.type(BackupsFields.CAP, "500")
        h.click(h.all().switch("Include jars"))
        h.clickChip("plugins")
        assertTrue(h.hasText("Unsaved changes"))
        h.click("Save")
        assertEquals(listOf(BackupSettings(listOf("world", "plugins"), true, 5, 500)), h.saves)
        assertEquals("save", h.state.pendingKey)
        assertTrue(h.hasButton("..."))
    }

    @Test
    fun `numbers that do not parse cannot be saved`() {
        val h = harness()
        h.type(BackupsFields.KEEP, "abc")
        assertTrue(h.field(BackupsFields.KEEP)!!.error)
        assertFalse(h.field(BackupsFields.CAP)!!.error)
        assertTrue(h.hasText(BackupsModel.ENTER_NUMBERS))
        assertTrue(h.state.dirty)
        assertNull(h.state.draft)
        assertTrue(h.enabled("Save"))
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        assertEquals(listOf(Triple(ToastKind.DANGER, "Can't save", "Enter whole numbers.")), h.toasts)
    }

    @Test
    fun `numbers out of range say why`() {
        val h = harness()
        h.type(BackupsFields.KEEP, "0")
        val problem = backupSettingsProblem(h.state.draft!!)!!
        assertTrue(h.hasText(problem))
        h.click("Save")
        assertTrue(h.saves.isEmpty())
        assertEquals(listOf(Triple(ToastKind.DANGER, "Can't save", problem)), h.toasts)
    }

    @Test
    fun `a blank Keep means the server's number and a blank Cap means no cap`() {
        val h = harness(backupStatus(settings = BackupSettings(selection = listOf("world"), keep = 7, maxTotalMb = 250)))
        h.type(BackupsFields.KEEP, "")
        h.type(BackupsFields.CAP, "")
        assertEquals(7, h.state.draft!!.keep)
        assertEquals(0L, h.state.draft!!.maxTotalMb)
        assertTrue(h.state.dirty)
    }

    @Test
    fun `a saved change becomes the baseline and the server's answer replaces the draft`() {
        val h = harness()
        h.clickChip("plugins")
        h.click("Save")
        h.answer(message = "Saved.")
        assertEquals(listOf(Triple(ToastKind.SUCCESS, "Backups", "Saved.")), h.toasts)
        assertEquals(2, h.statusRequests)
        assertNull(h.state.pendingRequestId)
        // The server confirms the new picks.
        h.answerStatus(backupStatus(settings = BackupSettings(selection = listOf("world", "plugins"), keep = 10)))
        assertFalse(h.state.dirty)
        assertEquals(setOf("world", "plugins"), h.state.selection)
    }

    @Test
    fun `edits survive the server's refresh, but an untouched page follows it`() {
        val h = harness()
        h.clickChip("plugins")
        h.answerStatus(backupStatus(settings = BackupSettings(selection = listOf("server.properties"), keep = 3)))
        assertEquals(setOf("world", "plugins"), h.state.selection)
        assertEquals("10", h.state.keepText)

        val other = harness()
        other.answerStatus(backupStatus(settings = BackupSettings(selection = listOf("server.properties"), keep = 3, maxTotalMb = 9)))
        assertEquals(setOf("server.properties"), other.state.selection)
        assertEquals("3", other.state.keepText)
        assertEquals("9", other.state.capText)
        assertFalse(other.state.dirty)
    }

    // ---- Back up now ----

    @Test
    fun `Back up now starts a backup and waits for the answer`() {
        val h = harness()
        h.click("Back up now")
        assertEquals(listOf(BackupActionCall("start", "")), h.actions)
        assertEquals("start", h.state.pendingKey)
        assertTrue(h.hasButton("..."))
        // Everything that sends is disabled meanwhile; Refresh only reads.
        assertTrue(h.enabled("Refresh"))
        assertFalse(h.buttons("Delete").any { it.onClick != null })
        h.click("Refresh")
        h.answer(message = "Backup started.")
        assertEquals(listOf(Triple(ToastKind.SUCCESS, "Backups", "Backup started.")), h.toasts)
        assertTrue(h.enabled("Back up now"))
        assertEquals(3, h.statusRequests)
    }

    @Test
    fun `a failed backup request says why`() {
        val h = harness()
        h.click("Back up now")
        h.answer(success = false, message = "Disk full")
        assertEquals(listOf(Triple(ToastKind.DANGER, "Couldn't do that", "Disk full")), h.toasts)
        assertNull(h.state.pendingRequestId)
    }

    @Test
    fun `an answer to another request is ignored`() {
        val h = harness()
        h.click("Back up now")
        h.session.result = BackupResultPacket("backup_result", "someone-else", "start", true, "x")
        h.frame()
        assertNotNull(h.state.pendingRequestId)
        assertTrue(h.toasts.isEmpty())
    }

    @Test
    fun `a request that was not sent does not wait`() {
        val h = harness()
        h.requestId = { "" }
        h.click("Back up now")
        assertNull(h.state.pendingRequestId)
        assertNull(h.state.pendingKey)
        assertTrue(h.enabled("Back up now"))
    }

    @Test
    fun `starting with unsaved picks warns first`() {
        val h = harness()
        h.clickChip("plugins")
        h.click("Back up now")
        assertEquals(ToastKind.WARN, h.toasts.first().first)
        assertEquals("Unsaved picks", h.toasts.first().second)
        assertEquals(listOf(BackupActionCall("start", "")), h.actions)
    }

    // ---- The backup being made ----

    @Test
    fun `the backup being made shows its progress and blocks starting another`() {
        val h = harness(backupStatus(active = backupRun(), lastFailure = "ignored while running"))
        assertTrue(h.hasText("Zipping backup-1.zip: 12 of 48 files"))
        assertTrue(h.texts().any { it.startsWith("by Admin at ") && it.endsWith("5.0 MB of 20.0 MB") })
        assertEquals(listOf(0.25f), h.draw().bars)
        assertFalse(h.enabled("Back up now"))
        assertFalse(h.texts().any { it.startsWith("Last backup failed") })
    }

    @Test
    fun `preparing says what the server is doing`() {
        val h = harness(backupStatus(active = preparingRun()))
        assertTrue(h.hasText("Saving the worlds before zipping..."))
        assertEquals(listOf(0f), h.draw().bars)
        h.answerStatus(backupStatus(active = preparingRun("Flushing the worlds")))
        assertTrue(h.hasText("Flushing the worlds"))
    }

    @Test
    fun `the last failure shows when nothing is running`() {
        val h = harness(backupStatus(lastFailure = "Out of space"))
        assertTrue(h.hasText("Last backup failed: Out of space"))
        assertTrue(h.draw().bars.isEmpty())
    }

    // ---- Keep and Delete ----

    @Test
    fun `Keep marks a backup and Unkeep lets it go`() {
        val h = harness()
        h.click(h.buttons("Keep")[0])
        assertEquals(listOf(BackupActionCall("keep", "a.zip")), h.actions)
        assertEquals("keep:a.zip", h.state.pendingKey)
        h.answer(message = "Kept.")
        h.click(h.buttons("Unkeep")[0])
        assertEquals(BackupActionCall("unkeep", "b.zip"), h.actions.last())
    }

    @Test
    fun `picked backups are deleted one after another after one question`() {
        val h = harness()
        var run: (() -> Unit)? = null
        h.confirmHook = { run = it }
        val rows =
            h.state
                .sortedBackups(
                    h.state.status.packet!!
                        .backups,
                ).map { it.name }
        h.state.picked.click(rows[0], Keys.MOD_CONTROL, rows)
        h.state.picked.click(rows[1], Keys.MOD_SHIFT, rows)
        h.frame()
        assertTrue(h.buttons("Delete 2").isNotEmpty())
        h.state.deletePicked()
        assertEquals("Delete 2 backups?", h.confirms.single().first)
        assertEquals(ModalKind.IRREVERSIBLE, h.confirms.single().third)
        run!!.invoke()
        h.frame()
        assertEquals(listOf(BackupActionCall("delete", rows[0])), h.actions)
        h.answer(message = "Deleted ${rows[0]}")
        assertEquals(BackupActionCall("delete", rows[1]), h.actions.last())
        h.answer(message = "Deleted ${rows[1]}")
        assertEquals(Triple(ToastKind.SUCCESS, "Backups", "Deleted 2 backups"), h.toasts.last())
        assertFalse(h.state.bulkRunning)
    }

    @Test
    fun `the size header sorts the biggest first`() {
        val h = harness(backupStatus(listOf(backupEntry("small.zip", sizeBytes = 10), backupEntry("big.zip", sizeBytes = 99))))
        h.state.sort = h.state.sort.toggled(BackupsModel.SORT_SIZE)
        assertEquals(
            listOf("big.zip", "small.zip"),
            h.state
                .sortedBackups(
                    h.state.status.packet!!
                        .backups,
                ).map { it.name },
        )
    }

    @Test
    fun `Delete asks first and only then removes the backup`() {
        val h = harness()
        var run: (() -> Unit)? = null
        h.confirmHook = { run = it }
        h.click(h.buttons("Delete")[1])
        assertEquals(listOf(Triple("Delete b.zip?", BackupsModel.DELETE_MESSAGE, ModalKind.IRREVERSIBLE)), h.confirms)
        assertTrue(h.actions.isEmpty())
        run!!.invoke()
        h.frame()
        assertEquals(listOf(BackupActionCall("delete", "b.zip")), h.actions)
        assertEquals("delete:b.zip", h.state.pendingKey)
        h.answer(message = "Deleted b.zip")
        assertEquals(Triple(ToastKind.SUCCESS, "Backups", "Deleted b.zip"), h.toasts.last())
    }

    @Test
    fun `a declined delete sends nothing`() {
        val h = harness()
        h.confirmHook = { }
        h.click(h.buttons("Delete")[0])
        assertEquals(1, h.confirms.size)
        assertTrue(h.actions.isEmpty())
    }

    // ---- Nightly ----

    @Test
    fun `the nightly backup asks first, then adds the Events rule`() {
        val h = harness()
        var run: (() -> Unit)? = null
        h.confirmHook = { run = it }
        h.click("Add nightly backup")
        assertEquals(listOf(Triple(BackupsModel.NIGHTLY_TITLE, BackupsModel.NIGHTLY_MESSAGE, ModalKind.INFO)), h.confirms)
        assertTrue(h.rules.isEmpty())
        run!!.invoke()
        h.frame()
        assertEquals(1, h.rules.size)
        assertEquals("04:00", h.rules[0].trigger.time)
        assertEquals(
            EVENT_ACTION_BACKUP,
            h.rules[0]
                .actions
                .single()
                .kind,
        )
        assertTrue(h.hasButton("..."))
        assertFalse(h.enabled("..."))

        h.session.ruleResult = EventResultPacket("event_result", "request-1", "save", true, "Saved")
        h.frame()
        assertEquals(listOf(Triple(ToastKind.SUCCESS, "Nightly backup added", BackupsModel.NIGHTLY_ADDED_MESSAGE)), h.toasts)
        assertFalse(h.hasButton("Add nightly backup"))
        // Asked once on showing the page and again for the new rule.
        assertEquals(2, h.ruleRequests)
    }

    @Test
    fun `the nightly button waits for the rules and goes once one backs up on a schedule`() {
        val h = harness()
        assertEquals(1, h.ruleRequests)
        h.session.rulesKnown = false
        h.frame()
        assertFalse(h.hasButton("Add nightly backup"))
        h.session.rulesKnown = true
        h.session.rules = listOf(BackupsModel.nightlyRule().copy(enabled = false))
        h.frame()
        assertFalse(h.hasButton("Add nightly backup"))
        h.session.rules = emptyList()
        h.frame()
        assertTrue(h.hasButton("Add nightly backup"))
    }

    @Test
    fun `asking twice for the nightly backup adds one rule`() {
        val h = harness()
        val accepts = mutableListOf<() -> Unit>()
        h.confirmHook = { accepts += it }
        h.state.addNightly()
        h.state.addNightly()
        accepts.toList().forEach { it() }
        h.state.addNightly()
        assertEquals(1, h.rules.size)
    }

    @Test
    fun `a rejected nightly rule says why`() {
        val h = harness()
        h.click("Add nightly backup")
        h.session.ruleResult = EventResultPacket("event_result", "request-1", "save", false, "Too many rules")
        h.frame()
        assertEquals(listOf(Triple(ToastKind.DANGER, "Couldn't add the rule", "Too many rules")), h.toasts)
    }

    @Test
    fun `the nightly button needs Events on the server and room on the row`() {
        val h = harness()
        h.session.eventsSupported = false
        h.frame()
        assertFalse(h.hasButton("Add nightly backup"))
        h.session.eventsSupported = true
        h.frame()
        assertTrue(h.hasButton("Add nightly backup"))
        val narrow = harness(width = 420)
        assertFalse(narrow.hasButton("Add nightly backup"))
    }

    // ---- Snapshot ----

    @Test
    fun `the snapshot copies the page's state`() {
        val h = harness()
        h.clickChip("plugins")
        h.click("Back up now")
        val snap = h.state.snapshot()
        assertEquals(BackupsView.READY, snap.view)
        assertEquals(setOf("world", "plugins"), snap.selection)
        assertTrue(snap.dirty)
        assertEquals("start", snap.pendingKey)
        assertEquals("request-1", snap.pendingRequestId)
        assertNull(snap.ruleRequestId)
    }

    @Test
    fun `chips stay inside the page at GUI scale 3`() {
        val items = (1..12).map { BackupItem("folder-$it", "other", directory = true) }
        for (width in listOf(411, 572)) {
            val h = BackupsHarness(backupStatus(items = items), width = width, height = 303)
            val chips = items.filter { h.hasChip(it.path) }.map { h.chip(it.path).bounds }
            assertTrue(chips.isNotEmpty())
            assertTrue(chips.all { it.right <= width - VenusDimensions.CONTENT_PADDING }, "$width: $chips")
            h.dispose()
        }
    }

    @Test
    fun `the size header ends where the sizes do`() {
        val h = BackupsHarness(backupStatus(listOf(backupEntry("a.zip"))))
        val size = h.all().filterIsInstance<TextNode>().first { it.text == BackupsModel.formatBytes(3L shl 20) }
        // The header's text sits its padding in from the button's end.
        assertEquals(size.bounds.right, h.button("Size").bounds.right - Space.SM)
        h.dispose()
    }
}
