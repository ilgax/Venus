package dev.ilgax.venus.client.ui.page.backups

import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.protocol.BackupItem
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.state.BackupStatusView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupsModelTest {
    private val base = BackupSettings(selection = listOf("world", "plugins"), includeJars = false, keep = 10, maxTotalMb = 0)

    @Test
    fun `sizes read as bytes, KB, MB and GB`() {
        assertEquals("12 B", BackupsModel.formatBytes(12))
        assertEquals("3 KB", BackupsModel.formatBytes(3 * 1024 + 5))
        assertEquals("1.5 MB", BackupsModel.formatBytes(3L shl 19))
        assertEquals("2.0 GB", BackupsModel.formatBytes(2L shl 30))
    }

    @Test
    fun `the summary counts backups and shows size only when there are some`() {
        assertEquals("0 backups  ·  12.0 GB free", BackupsModel.summary(0, 0, 12L shl 30))
        assertEquals("1 backup  ·  1.5 MB", BackupsModel.summary(1, 3L shl 19, null))
        assertEquals("3 backups  ·  2.0 GB  ·  1.0 GB free", BackupsModel.summary(3, 2L shl 30, 1L shl 30))
    }

    @Test
    fun `the nightly rule backs up daily at 04 00`() {
        val rule = BackupsModel.nightlyRule()
        assertEquals("Nightly backup", rule.name)
        assertTrue(rule.enabled)
        assertEquals("04:00", rule.trigger.time)
        assertEquals(listOf(EventAction(EVENT_ACTION_BACKUP)), rule.actions)
    }

    @Test
    fun `items are coloured by kind`() {
        assertEquals(VenusTheme.SUCCESS, BackupsModel.itemColor(BackupItem("world", "world", true)))
        assertEquals(VenusTheme.ACCENT, BackupsModel.itemColor(BackupItem("config", "config", true)))
        assertEquals(VenusTheme.TEXT, BackupsModel.itemColor(BackupItem("plugins", "folder", true)))
    }

    @Test
    fun `the draft takes the numbers, falling back to the server's keep and no cap when blank`() {
        val draft = BackupsModel.draft(base, listOf("world"), true, "5", "250")
        assertEquals(BackupSettings(listOf("world"), true, 5, 250), draft)
        assertEquals(base.copy(selection = listOf("world", "plugins")), BackupsModel.draft(base, base.selection, false, "", ""))
        assertNull(BackupsModel.draft(base, base.selection, false, "x", ""))
        assertNull(BackupsModel.draft(base, base.selection, false, "5", "1.5"))
    }

    @Test
    fun `a draft is dirty when it differs, ignoring the order of the picks`() {
        assertFalse(BackupsModel.isDirty(base, BackupsModel.draft(base, listOf("plugins", "world"), false, "10", "")))
        assertTrue(BackupsModel.isDirty(base, BackupsModel.draft(base, listOf("world"), false, "10", "")))
        assertTrue(BackupsModel.isDirty(base, BackupsModel.draft(base, base.selection, true, "10", "")))
        assertTrue(BackupsModel.isDirty(base, BackupsModel.draft(base, base.selection, false, "11", "")))
        assertTrue(BackupsModel.isDirty(base, null))
    }

    @Test
    fun `the cap box is empty for no cap`() {
        assertEquals("", BackupsModel.capText(base))
        assertEquals("500", BackupsModel.capText(base.copy(maxTotalMb = 500)))
    }

    @Test
    fun `the caption reports the error first, then waiting, then the totals`() {
        val waiting = BackupStatusView()
        assertEquals("Asking the server...", BackupsModel.caption(waiting, waitedOut = false).text)
        assertEquals(VenusTheme.TEXT_DISABLED, BackupsModel.caption(waiting, waitedOut = false).color)
        assertEquals("The server didn't answer; try Refresh", BackupsModel.caption(waiting, waitedOut = true).text)
        assertEquals(VenusTheme.WARNING, BackupsModel.caption(waiting, waitedOut = true).color)
        val failed = BackupsModel.caption(BackupStatusView(error = "Nope"), waitedOut = true)
        assertEquals("Nope", failed.text)
        assertEquals(VenusTheme.DANGER, failed.color)
        val ready = BackupsModel.caption(BackupStatusView("a", backupStatus(listOf(backupEntry("a.zip")))), waitedOut = false)
        assertEquals("1 backup  ·  3.0 MB  ·  40.0 GB free", ready.text)
    }

    @Test
    fun `the hint tells what is wrong, that there are changes, or how backups work`() {
        assertEquals("Keep 0", BackupsModel.hint(dirty = true, problem = "Keep 0").text)
        assertEquals("Unsaved changes", BackupsModel.hint(dirty = true, problem = null).text)
        assertEquals(VenusTheme.WARNING, BackupsModel.hint(dirty = true, problem = null).color)
        assertEquals(BackupsModel.HINT, BackupsModel.hint(dirty = false, problem = "ignored").text)
    }

    @Test
    fun `refresh is quicker while a backup runs`() {
        assertEquals(BackupsModel.IDLE_REFRESH_MS, BackupsModel.refreshEveryMs(null))
        assertEquals(BackupsModel.IDLE_REFRESH_MS, BackupsModel.refreshEveryMs(backupStatus()))
        assertEquals(BackupsModel.ACTIVE_REFRESH_MS, BackupsModel.refreshEveryMs(backupStatus(active = backupRun())))
    }

    @Test
    fun `the active backup's headline, progress and details`() {
        val zipping = backupRun()
        assertEquals("Zipping backup-1.zip: 12 of 48 files", BackupsModel.activeHeadline(zipping))
        assertEquals(0.25f, BackupsModel.progress(zipping))
        assertEquals("by Admin at ${RunTimes.formatWhen(zipping.startedAt)}  ·  5.0 MB of 20.0 MB", BackupsModel.activeDetails(zipping))
        val preparing = preparingRun()
        assertEquals("Saving the worlds before zipping...", BackupsModel.activeHeadline(preparing))
        assertEquals("Flushing", BackupsModel.activeHeadline(preparingRun("Flushing")))
        assertEquals(0f, BackupsModel.progress(preparing))
        assertEquals("by Admin at ${RunTimes.formatWhen(preparing.startedAt)}", BackupsModel.activeDetails(preparing))
    }

    @Test
    fun `a backup's row says when, who, how many files and what was left out`() {
        val plain = backupEntry("b.zip", kept = false)
        assertEquals(RunTimes.formatWhen(plain.createdAt), BackupsModel.backupTitle(plain))
        assertEquals("b.zip  ·  by Admin  ·  120 files", BackupsModel.backupDetails(plain))
        assertEquals(VenusTheme.TEXT_DISABLED, BackupsModel.backupDetailsColor(plain))
        assertEquals(VenusTheme.SUCCESS, BackupsModel.backupDotColor(plain))
        assertEquals("keep", BackupsModel.keepAction(plain))

        val kept = backupEntry("k.zip", kept = true, startedBy = "", skipped = 3)
        assertEquals(RunTimes.formatWhen(kept.createdAt) + "  ·  kept", BackupsModel.backupTitle(kept))
        assertEquals("k.zip  ·  120 files  ·  3 unreadable, left out", BackupsModel.backupDetails(kept))
        assertEquals(VenusTheme.WARNING, BackupsModel.backupDetailsColor(kept))
        assertEquals(VenusTheme.ACCENT, BackupsModel.backupDotColor(kept))
        assertEquals("unkeep", BackupsModel.keepAction(kept))
        assertEquals("Delete k.zip?", BackupsModel.deleteTitle(kept))
    }

    @Test
    fun `chips wrap at the width and drop what does not fit the rows`() {
        val widths = listOf(50, 50, 50, 50, 50)
        // Each chip takes its width and a gap of 4: three fit in 170.
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4)), BackupsModel.chipRows(widths, 170, 3))
        assertEquals(listOf(listOf(0, 1, 2)), BackupsModel.chipRows(widths, 170, 1))
        assertEquals(listOf(listOf(0), listOf(1)), BackupsModel.chipRows(listOf(300, 300), 100, 5))
        assertTrue(BackupsModel.chipRows(emptyList(), 100, 3).isEmpty())
    }

    @Test
    fun `chip rows are limited to the top half of the page`() {
        assertEquals(1, BackupsModel.maxChipRows(100, 9))
        assertTrue(BackupsModel.maxChipRows(312, 9) > BackupsModel.maxChipRows(200, 9))
        // 312 tall: rows start at 18 + 8 + 9 + 4 = 39 and each takes 18; the next must end by 156.
        assertEquals(6, BackupsModel.maxChipRows(312, 9))
    }

    @Test
    fun `the nightly button needs room beside Save`() {
        val used = BackupsModel.settingsRowWidth(jarsWidth = 84, keepLabelWidth = 24, capLabelWidth = 36, saveWidth = 46)
        assertEquals(84 + 8 + 24 + 4 + 40 + 6 + 36 + 4 + 56 + 6 + 46, used)
        assertTrue(BackupsModel.nightlyFits(532, 130, used))
        assertFalse(BackupsModel.nightlyFits(used + 130, 130, used))
        assertFalse(BackupsModel.nightlyFits(300, 130, used))
    }
}
