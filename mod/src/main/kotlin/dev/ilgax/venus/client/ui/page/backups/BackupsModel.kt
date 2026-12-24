package dev.ilgax.venus.client.ui.page.backups

import dev.ilgax.venus.client.ui.compose.ui.SortColumn
import dev.ilgax.venus.client.ui.compose.ui.TableSort
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.protocol.BACKUP_ITEM_CONFIG
import dev.ilgax.venus.protocol.BACKUP_ITEM_WORLD
import dev.ilgax.venus.protocol.BACKUP_STATE_ZIPPING
import dev.ilgax.venus.protocol.BackupEntry
import dev.ilgax.venus.protocol.BackupItem
import dev.ilgax.venus.protocol.BackupRunPacket
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.BackupStatusPacket
import dev.ilgax.venus.protocol.EVENT_ACTION_BACKUP
import dev.ilgax.venus.protocol.EVENT_DAYS
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_DAILY
import dev.ilgax.venus.protocol.EVENT_SCHEDULE_INTERVAL
import dev.ilgax.venus.protocol.EVENT_TRIGGER_SCHEDULE
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.protocol.RESTORE_PREPARING
import dev.ilgax.venus.state.BackupStatusView
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A line of text with the colour the page draws it in. */
data class BackupsLine(
    val text: String,
    val color: Int,
)

/**
 * The Backups page's decisions that need no screen: wording, colours, the settings draft, how the
 * pick chips wrap and when the nightly button fits. Both the classic and the Compose Backups page
 * use it, so they stay in step.
 */
object BackupsModel {
    const val LINE_HEIGHT = 12
    val ROW_HEIGHT: Int get() = 32 + VenusDimensions.GROW
    val BUTTON_H: Int get() = 18 + VenusDimensions.GROW
    const val CHIP_H = 14
    const val CHIP_GAP = Space.XS
    const val ACTIVE_HEIGHT = 40
    const val REFRESH_W = 60
    const val DELETE_W = 50
    const val RESTORE_W = 52
    const val KEEP_BUTTON_W = 52
    const val KEEP_W = 40
    const val CAP_W = 56

    /** Width the button labels add to their text, as on the classic page. */
    const val BUTTON_PAD = Space.XL

    /** How long the page waits for the first status before it says the server didn't answer. */
    const val LOAD_TIMEOUT_MS = 6_000L

    /** How often the status is asked again while a backup runs. */
    const val ACTIVE_REFRESH_MS = 2_000L

    /** How often the status is asked again otherwise. */
    const val IDLE_REFRESH_MS = 15_000L
    const val DEFAULT_KEEP_PLACEHOLDER = "10"
    const val CAP_PLACEHOLDER = "no cap"

    /** Characters the Keep and Cap boxes take. */
    const val NUMBER_LENGTH = 7
    const val NIGHTLY_TIME = "04:00"
    const val HINT = "Jars are left out unless included. Download backups from Files, under Backups."
    const val NO_BACKUPS = "No backups yet"
    const val NO_ITEMS = "Nothing in the server folder to back up"
    const val ENTER_NUMBERS = "Enter whole numbers."

    fun itemColor(item: BackupItem): Int =
        when (item.kind) {
            BACKUP_ITEM_WORLD -> VenusTheme.SUCCESS
            BACKUP_ITEM_CONFIG -> VenusTheme.ACCENT
            else -> VenusTheme.TEXT
        }

    fun nightlyRule(): EventRule =
        EventRule(
            "",
            "Nightly backup",
            true,
            EventTrigger(EVENT_TRIGGER_SCHEDULE, EVENT_SCHEDULE_DAILY, time = NIGHTLY_TIME),
            listOf(EventAction(EVENT_ACTION_BACKUP)),
        )

    /** "3 backups · 1.2 GB · 40.0 GB free" */
    fun summary(
        count: Int,
        totalBytes: Long,
        freeBytes: Long?,
    ): String =
        listOfNotNull(
            if (count == 1) "1 backup" else "$count backups",
            formatBytes(totalBytes).takeIf { count > 0 },
            freeBytes?.let { "${formatBytes(it)} free" },
        ).joinToString("  ·  ")

    fun formatBytes(bytes: Long): String =
        when {
            bytes >= 1L shl 30 -> String.format(Locale.ROOT, "%.1f GB", bytes / (1L shl 30).toDouble())
            bytes >= 1L shl 20 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1L shl 20).toDouble())
            bytes >= 1024 -> "${bytes / 1024} KB"
            else -> "$bytes B"
        }

    /** Whether [rule] makes a backup on a schedule, switched on or not. */
    fun backsUpOnSchedule(rule: EventRule): Boolean =
        rule.trigger.kind == EVENT_TRIGGER_SCHEDULE && rule.actions.any { it.kind == EVENT_ACTION_BACKUP }

    /**
     * When the next enabled scheduled rule with a backup action runs, on the server's clock: "Next backup
     * today at 03:00", "tomorrow", or the weekday. Interval rules say how often; cron rules only that they
     * are scheduled. Null when no rule backs up on a schedule.
     */
    fun nextBackup(
        rules: List<EventRule>,
        serverTime: String,
        now: Long,
    ): String? {
        val scheduled = rules.filter { it.enabled && backsUpOnSchedule(it) }
        if (scheduled.isEmpty()) return null
        val zone = runCatching { ZoneId.of(serverTime.substringAfter(' ', "").trim()) }.getOrNull() ?: ZoneId.systemDefault()
        val at = Instant.ofEpochMilli(now).atZone(zone)
        val daily =
            scheduled
                .filter { it.trigger.schedule == EVENT_SCHEDULE_DAILY }
                .mapNotNull { nextDaily(it.trigger.time, it.trigger.days, at) }
                .minOrNull()
        if (daily != null) {
            val days = ChronoUnit.DAYS.between(at.toLocalDate(), daily.toLocalDate())
            val day =
                when (days) {
                    0L -> "today"
                    1L -> "tomorrow"
                    else -> daily.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                }
            return "Next backup $day at ${TIME.format(daily)}"
        }
        val every = scheduled.filter { it.trigger.schedule == EVENT_SCHEDULE_INTERVAL }.minOfOrNull { it.trigger.intervalMinutes }
        if (every != null && every > 0) {
            return "Backs up every " + if (every % MINUTES_PER_HOUR == 0) "${every / MINUTES_PER_HOUR} h" else "$every min"
        }
        return "Backs up on a schedule"
    }

    /** The next time a daily rule at [time] (HH:MM) on [days] (empty for every day) runs after [at]. */
    private fun nextDaily(
        time: String,
        days: List<String>,
        at: ZonedDateTime,
    ): ZonedDateTime? {
        val parts = time.split(':')
        val hour =
            parts
                .getOrNull(0)
                ?.trim()
                ?.toIntOrNull()
                ?.takeIf { it in 0..23 } ?: return null
        val minute =
            parts
                .getOrNull(1)
                ?.trim()
                ?.toIntOrNull()
                ?.takeIf { it in 0..59 } ?: return null
        for (offset in 0..DAYS_PER_WEEK) {
            val candidate =
                at
                    .toLocalDate()
                    .plusDays(offset.toLong())
                    .atTime(hour, minute)
                    .atZone(at.zone)
            val day = EVENT_DAYS[candidate.dayOfWeek.value - 1]
            if (candidate.isAfter(at) && (days.isEmpty() || day in days)) return candidate
        }
        return null
    }

    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private const val DAYS_PER_WEEK = 7
    private const val MINUTES_PER_HOUR = 60

    /** How full the backups' room is: their size against their size plus the free space, from 0 to 1; null when unknown or empty. */
    fun spaceFraction(packet: BackupStatusPacket): Float? {
        val free = packet.freeBytes ?: return null
        if (packet.totalBytes <= 0) return null
        val all = packet.totalBytes + free
        return if (all <= 0) null else packet.totalBytes.toFloat() / all
    }

    /** The space bar's colour: calm until the free space runs low. */
    fun spaceColor(fraction: Float): Int =
        when {
            fraction >= SPACE_DANGER -> VenusTheme.DANGER
            fraction >= SPACE_WARNING -> VenusTheme.WARNING
            else -> VenusTheme.ACCENT
        }

    private const val SPACE_WARNING = 0.8f
    private const val SPACE_DANGER = 0.95f

    // ---- Header ----

    /** The line left of the buttons: the totals, or why there are none yet. [waitedOut] is whether the first status has been asked for too long. */
    fun caption(
        view: BackupStatusView,
        waitedOut: Boolean,
    ): BackupsLine {
        val packet = view.packet
        return when {
            view.error != null -> BackupsLine(view.error, VenusTheme.DANGER)
            packet == null && waitedOut -> BackupsLine("The server didn't answer; try Refresh", VenusTheme.WARNING)
            packet == null -> BackupsLine("Asking the server...", VenusTheme.TEXT_DISABLED)
            else -> BackupsLine(summary(packet.total, packet.totalBytes, packet.freeBytes), VenusTheme.TEXT_MUTED)
        }
    }

    /** How often to ask for the status: faster while [packet] says a backup is running. */
    fun refreshEveryMs(packet: BackupStatusPacket?): Long =
        if (packet?.active != null || packet?.restore?.state == RESTORE_PREPARING) ACTIVE_REFRESH_MS else IDLE_REFRESH_MS

    /** Width of a button that sizes to [label]. */
    fun buttonWidth(labelWidth: Int): Int = labelWidth + BUTTON_PAD

    // ---- What goes in ----

    /** The chip text of the thing named [path]; picks the server no longer has say "(gone)". */
    fun chipLabel(
        path: String,
        gone: Boolean,
    ): String = path + if (gone) " (gone)" else ""

    /**
     * How many rows of pick chips fit in a page [innerHeight] tall: the first always, then each one that
     * ends before the page's middle, as the classic page left the rest out.
     */
    fun maxChipRows(
        innerHeight: Int,
        lineHeight: Int,
    ): Int {
        var rows = 1
        var y = BUTTON_H + VenusSpacing.SM + lineHeight + 4
        while (true) {
            y += CHIP_H + CHIP_GAP
            if (y + CHIP_H > innerHeight / 2) return rows
            rows++
        }
    }

    /**
     * Splits chips of [widths] pixels into rows no wider than [maxWidth] (a chip too wide for a row
     * still gets one), keeping the first [maxRows]. Returns the chip indexes of each row.
     */
    fun chipRows(
        widths: List<Int>,
        maxWidth: Int,
        maxRows: Int,
    ): List<List<Int>> {
        val rows = mutableListOf<MutableList<Int>>()
        var x = 0
        for ((index, w) in widths.withIndex()) {
            if (rows.isEmpty() || (x > 0 && x + w > maxWidth)) {
                if (rows.size == maxRows) break
                rows += mutableListOf<Int>()
                x = 0
            }
            rows.last() += index
            x += w + CHIP_GAP
        }
        return rows
    }

    // ---- Settings draft ----

    /** The settings the panel would save, or null while the numbers don't parse. */
    fun draft(
        base: BackupSettings,
        selection: Collection<String>,
        includeJars: Boolean,
        keepText: String,
        capText: String,
    ): BackupSettings? {
        val keep = keepText.ifBlank { base.keep.toString() }.toIntOrNull() ?: return null
        val cap = capText.ifBlank { "0" }.toLongOrNull() ?: return null
        return base.copy(selection = selection.toList(), includeJars = includeJars, keep = keep, maxTotalMb = cap)
    }

    /** Whether the Keep or Cap box holds something that isn't a whole number; empty is fine. */
    fun notWhole(text: String): Boolean = text.isNotBlank() && text.toLongOrNull() == null

    /** Whether [draft] differs from [base] (null means the numbers don't parse, which counts as a change). */
    fun isDirty(
        base: BackupSettings,
        draft: BackupSettings?,
    ): Boolean = draft == null || draft.copy(selection = draft.selection.sorted()) != base.copy(selection = base.selection.sorted())

    /** What the Cap box holds for [settings]. */
    fun capText(settings: BackupSettings): String = if (settings.maxTotalMb > 0) settings.maxTotalMb.toString() else ""

    /** The line under the settings row: what is wrong with the draft, that it has changes, or how backups work. */
    fun hint(
        dirty: Boolean,
        problem: String?,
    ): BackupsLine =
        when {
            dirty && problem != null -> BackupsLine(problem, VenusTheme.DANGER)
            dirty -> BackupsLine("Unsaved changes", VenusTheme.WARNING)
            else -> BackupsLine(HINT, VenusTheme.TEXT_DISABLED)
        }

    /** Width of the settings row from Include jars to the end of Save, given the widths of its labels and of Save. */
    fun settingsRowWidth(
        jarsWidth: Int,
        keepLabelWidth: Int,
        capLabelWidth: Int,
        saveWidth: Int,
    ): Int =
        jarsWidth + VenusSpacing.SM +
            keepLabelWidth + 4 + KEEP_W + VenusSpacing.SM +
            capLabelWidth + 4 + CAP_W + VenusSpacing.SM +
            saveWidth

    /** Whether the nightly button has room beside a settings row [usedWidth] wide, on a page [innerWidth] wide. */
    fun nightlyFits(
        innerWidth: Int,
        nightlyWidth: Int,
        usedWidth: Int,
    ): Boolean = innerWidth - nightlyWidth > usedWidth + VenusSpacing.SM

    // ---- Active backup ----

    fun activeHeadline(run: BackupRunPacket): String =
        if (run.state == BACKUP_STATE_ZIPPING) {
            "Zipping ${run.name}: ${run.filesDone} of ${run.filesTotal} files"
        } else {
            run.message.ifBlank { "Saving the worlds before zipping..." }
        }

    /** How far the zip has got, 0 to 1. */
    fun progress(run: BackupRunPacket): Float = if (run.bytesTotal > 0) run.bytesDone.toFloat() / run.bytesTotal else 0f

    fun activeDetails(run: BackupRunPacket): String =
        "by ${run.startedBy} at ${RunTimes.formatWhen(run.startedAt)}" +
            if (run.bytesTotal > 0) "  ·  ${formatBytes(run.bytesDone)} of ${formatBytes(run.bytesTotal)}" else ""

    // ---- Rows ----

    /** The first line of a backup's row: when it was made, and that it is kept. */
    fun backupTitle(backup: BackupEntry): String = RunTimes.formatWhen(backup.createdAt) + if (backup.kept) "  ·  kept" else ""

    /** The second line of a backup's row: the file, who made it, how many files and what was left out. */
    fun backupDetails(backup: BackupEntry): String =
        listOfNotNull(
            backup.name,
            "by ${backup.startedBy}".takeIf { backup.startedBy.isNotBlank() },
            "${backup.files} files",
            "${backup.skipped} unreadable, left out".takeIf { backup.skipped > 0 },
        ).joinToString("  ·  ")

    fun backupDetailsColor(backup: BackupEntry): Int = if (backup.skipped > 0) VenusTheme.WARNING else VenusTheme.TEXT_DISABLED

    /** The colour of the dot before a backup: the accent for kept ones. */
    fun backupDotColor(backup: BackupEntry): Int = if (backup.kept) VenusTheme.ACCENT else VenusTheme.SUCCESS

    /** The action that flips [backup]'s kept mark. */
    fun keepAction(backup: BackupEntry): String = if (backup.kept) "unkeep" else "keep"

    /** The title of the question before deleting [backup]; see [DELETE_MESSAGE]. */
    fun deleteTitle(backup: BackupEntry): String = "Delete ${backup.name}?"

    /** The question before deleting several backups; its object is what the user types. */
    fun bulkDeleteTitle(count: Int): String = "Delete $count backups?"

    const val BULK_DELETE_MESSAGE = "These zips are removed from the server's backups folder. This can't be undone."

    val SORT_DATE = SortColumn("date", "Date", startAscending = false)
    val SORT_NAME = SortColumn("name", "Name")
    val SORT_SIZE = SortColumn("size", "Size", startAscending = false)
    val DEFAULT_SORT = TableSort(SORT_DATE.key, false)

    /** [backups] in [sort]'s order; ties fall back to newest first. */
    fun sorted(
        backups: List<BackupEntry>,
        sort: TableSort,
    ): List<BackupEntry> {
        val primary: Comparator<BackupEntry> =
            when (sort.column) {
                SORT_NAME.key -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                SORT_SIZE.key -> compareBy { it.sizeBytes }
                else -> compareBy { it.createdAt }
            }
        val ordered = if (sort.ascending) primary else primary.reversed()
        return backups.sortedWith(ordered.then(compareByDescending { it.createdAt }))
    }

    const val DELETE_MESSAGE = "The zip is removed from the server's backups folder. This can't be undone."
    const val NIGHTLY_TITLE = "Back up every night?"
    const val NIGHTLY_MESSAGE =
        "Adds an Events rule that backs up at 04:00 on the server's clock. Change or remove it on the Events page."
    const val NIGHTLY_ADDED_MESSAGE = "It runs at 04:00 on the server's clock; edit it on the Events page."
}
