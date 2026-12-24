package dev.ilgax.venus.client.ui.page.auth

import dev.ilgax.venus.client.ui.component.VenusModal
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.VenusModalRequest
import dev.ilgax.venus.client.ui.page.RunTimes
import dev.ilgax.venus.client.ui.page.activity.ActivityModel
import dev.ilgax.venus.protocol.AccessKeyEntry

/** The approved-key list's wording and order, with no screen. */
object AccessKeysModel {
    const val UNKNOWN = "unknown"
    const val LAST_KEY_REASON = "The last key can only be revoked from the server console (venus revoke)"
    const val COLUMN_NAME = "name"
    const val COLUMN_USED = "used"

    /** How long a shown list is good for before it is asked for again, so "online now" stays true. */
    const val REFRESH_MS = 10_000L

    private const val SHORT_GROUPS = 4

    fun name(key: AccessKeyEntry): String = key.playerName.ifBlank { UNKNOWN }

    /** The first groups of the fingerprint, grouped as the trust dialog shows them. */
    fun shortFingerprint(fingerprint: String): String =
        VenusModal
            .fingerprintLines(fingerprint)
            .flatten()
            .take(SHORT_GROUPS)
            .joinToString(" ")

    fun approved(key: AccessKeyEntry): String {
        val at = key.approvedAt
        val by = key.approvedBy
        if (at == null && by == null) return "approved: $UNKNOWN"
        return "approved ${at?.let(RunTimes::formatWhen) ?: UNKNOWN} by ${by ?: UNKNOWN}"
    }

    fun lastUsed(
        key: AccessKeyEntry,
        now: Long,
    ): String {
        if (key.online) return "online now"
        val at = key.lastUsed ?: return "used: $UNKNOWN"
        val age = ActivityModel.relativeTime(now, at)
        return "used $age"
    }

    fun sorted(
        keys: List<AccessKeyEntry>,
        column: String,
        ascending: Boolean,
    ): List<AccessKeyEntry> {
        val order =
            if (column == COLUMN_NAME) {
                compareBy<AccessKeyEntry, String>(String.CASE_INSENSITIVE_ORDER) { name(it) }
            } else {
                // Online now is the most recent use there is.
                compareBy<AccessKeyEntry> { if (it.online) Long.MAX_VALUE else it.lastUsed ?: 0L }
            }
        return keys.sortedWith(if (ascending) order else order.reversed())
    }

    /** The dialog before [key] is revoked. Revoking your own asks for your name to be typed. */
    fun revokeRequest(
        key: AccessKeyEntry,
        onConfirm: () -> Unit,
    ): VenusModalRequest {
        val who = name(key)
        return VenusModalRequest(
            kind = ModalKind.DANGER,
            title = if (key.you) "Revoke your own key?" else "Revoke $who's key?",
            message =
                if (key.you) {
                    "This is the key you are signed in with ($who). You will lose access to Venus on this server at once, " +
                        "and someone has to approve you again. Type your name to confirm."
                } else {
                    "$who loses access to Venus at once. To get back in they have to be approved again."
                },
            confirmLabel = "Revoke",
            onConfirm = onConfirm,
            requiredText = if (key.you) who else null,
            fingerprints = listOf("$who's key" to key.fingerprint),
        )
    }
}
