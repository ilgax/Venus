package dev.ilgax.venus.client.ui.shell

import dev.ilgax.venus.client.ui.profile.UiModuleType
import dev.ilgax.venus.protocol.BackupRestoreState
import dev.ilgax.venus.protocol.RESTORE_FAILED
import dev.ilgax.venus.protocol.RESTORE_PENDING
import dev.ilgax.venus.state.AccessState
import dev.ilgax.venus.state.AddonState
import dev.ilgax.venus.state.BackupState
import dev.ilgax.venus.state.EventState

/**
 * What a page has that needs the player: a failed backup, add-on changes waiting for a restart, a broken
 * event rule. The sidebar marks the page with a dot until it is opened. Only what Venus has heard
 * from the server counts, so a page that was never loaded shows nothing.
 */
object PageAttention {
    /** One thing to act on; [key] changes when it is a new one, so a dot seen once stays away until then. */
    class Need(
        val key: String,
        val reason: String,
        val danger: Boolean = false,
    )

    fun of(type: UiModuleType): Need? =
        when (type) {
            UiModuleType.BACKUPS_WORKFLOW ->
                BackupState.status.packet?.let { packet ->
                    packet.lastFailure?.let { Need("backup:$it", "The last backup failed", danger = true) }
                        ?: packet.restore?.let(::restoreNeed)
                }
            UiModuleType.ADDONS_WORKFLOW ->
                AddonState.pendingChanges.takeIf { it > 0 }?.let { Need("restart:$it", restartReason(it)) }
            UiModuleType.EVENTS_WORKFLOW -> rulesNeed(EventState.rules.problems.keys)
            UiModuleType.AUTH_WORKFLOW -> accessNeed(AccessState.requests.map { it.id })
            else -> null
        }

    internal fun restoreNeed(restore: BackupRestoreState): Need? =
        when (restore.state) {
            RESTORE_PENDING -> Need("restore:${restore.requestedAt}", "Restart to restore a backup")
            RESTORE_FAILED -> Need("restore-failed:${restore.requestedAt}", "The restore failed", danger = true)
            else -> null
        }

    internal fun restartReason(changes: Int): String = "Restart to apply $changes change${if (changes == 1) "" else "s"}"

    internal fun accessNeed(waiting: List<String>): Need? {
        if (waiting.isEmpty()) return null
        val reason = if (waiting.size == 1) "Someone asks to use Venus" else "${waiting.size} people ask to use Venus"
        return Need("access:" + waiting.joinToString(","), reason)
    }

    internal fun rulesNeed(broken: Set<String>): Need? {
        if (broken.isEmpty()) return null
        val reason = if (broken.size == 1) "A rule has a problem" else "${broken.size} rules have problems"
        return Need("rules:" + broken.sorted().joinToString(","), reason)
    }
}
