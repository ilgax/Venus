package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.ACTIVITY_ADDONS
import dev.ilgax.venus.protocol.ACTIVITY_BACKUPS
import dev.ilgax.venus.protocol.ACTIVITY_CONFIGS
import dev.ilgax.venus.protocol.ACTIVITY_CONSOLE
import dev.ilgax.venus.protocol.ACTIVITY_EVENTS
import dev.ilgax.venus.protocol.ACTIVITY_FILES
import dev.ilgax.venus.protocol.ACTIVITY_PLAYERS
import dev.ilgax.venus.protocol.ACTIVITY_PROFILER
import dev.ilgax.venus.protocol.ACTIVITY_SETTINGS
import dev.ilgax.venus.protocol.AccessDecisionPacket
import dev.ilgax.venus.protocol.AccessRevokePacket
import dev.ilgax.venus.protocol.AddonActionPacket
import dev.ilgax.venus.protocol.AlertSubscribePacket
import dev.ilgax.venus.protocol.BackupActionPacket
import dev.ilgax.venus.protocol.BackupRestorePreviewPacket
import dev.ilgax.venus.protocol.BackupSettingsSavePacket
import dev.ilgax.venus.protocol.ChatSendPacket
import dev.ilgax.venus.protocol.ConfigSavePacket
import dev.ilgax.venus.protocol.ConsoleCmdPacket
import dev.ilgax.venus.protocol.EventBlockDeletePacket
import dev.ilgax.venus.protocol.EventBlockSavePacket
import dev.ilgax.venus.protocol.EventRuleActionPacket
import dev.ilgax.venus.protocol.EventRuleSavePacket
import dev.ilgax.venus.protocol.FileActionPacket
import dev.ilgax.venus.protocol.FileRootSavePacket
import dev.ilgax.venus.protocol.FileSearchPacket
import dev.ilgax.venus.protocol.FileTaskCancelPacket
import dev.ilgax.venus.protocol.FileTaskStartPacket
import dev.ilgax.venus.protocol.FileUploadStartPacket
import dev.ilgax.venus.protocol.IpBanPacket
import dev.ilgax.venus.protocol.PlayerActionPacket
import dev.ilgax.venus.protocol.PlayerAddPacket
import dev.ilgax.venus.protocol.ProfilerActionPacket
import dev.ilgax.venus.protocol.ServerSettingsSavePacket
import dev.ilgax.venus.protocol.WhitelistSetPacket
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.util.UUID

/** One line for the activity log: what [text] says and which [category] it belongs to. */
data class ActivitySummary(
    val category: String,
    val text: String,
)

/**
 * Turns a decoded mutating packet into its activity line. Add a branch to [summarize] for a new mutating
 * route; one that has none is still logged as "sent <type>" so nothing changes the server unseen. Reading
 * routes are left out here and never logged. Only names ever go in, never file contents, config values,
 * webhook URLs or the arguments of a command that may carry a password.
 */
class BackendActivitySummaries(
    private val platform: BackendPlatform,
    private val blockName: (String) -> String? = { null },
    private val ruleName: (String) -> String? = { null },
) {
    fun summarize(
        viewer: BackendPlayer,
        type: String,
        packet: Any,
    ): ActivitySummary? =
        when (packet) {
            is ConsoleCmdPacket -> ActivitySummary(ACTIVITY_CONSOLE, "ran `${commandText(packet.command)}`")
            is FileActionPacket -> ActivitySummary(ACTIVITY_FILES, fileAction(packet))
            is FileUploadStartPacket -> ActivitySummary(ACTIVITY_FILES, "uploaded ${packet.path} (${packet.sizeBytes} bytes)")
            is FileRootSavePacket ->
                ActivitySummary(
                    ACTIVITY_FILES,
                    "${if (packet.action == "remove") "removed" else "saved"} file root ${packet.label.ifBlank {
                        packet.id ?: packet.path
                    }}",
                )
            is PlayerActionPacket -> ActivitySummary(ACTIVITY_PLAYERS, playerAction(viewer, packet))
            is PlayerAddPacket -> ActivitySummary(ACTIVITY_PLAYERS, playerAdd(packet))
            is WhitelistSetPacket ->
                ActivitySummary(ACTIVITY_PLAYERS, "turned the whitelist ${if (packet.enabled) "on" else "off"}")
            is IpBanPacket -> ActivitySummary(ACTIVITY_PLAYERS, ipBan(packet))
            is AddonActionPacket -> ActivitySummary(ACTIVITY_ADDONS, addonAction(packet))
            is EventRuleSavePacket -> ActivitySummary(ACTIVITY_EVENTS, "saved rule ${packet.rule.name}")
            is EventRuleActionPacket -> ActivitySummary(ACTIVITY_EVENTS, ruleAction(packet))
            is EventBlockSavePacket -> ActivitySummary(ACTIVITY_EVENTS, "saved block ${packet.block.name}")
            is EventBlockDeletePacket ->
                ActivitySummary(ACTIVITY_EVENTS, "deleted block ${blockName(packet.blockId) ?: packet.blockId}")
            is BackupActionPacket -> ActivitySummary(ACTIVITY_BACKUPS, backupAction(packet))
            is BackupRestorePreviewPacket -> null
            is BackupSettingsSavePacket -> ActivitySummary(ACTIVITY_BACKUPS, "saved backup settings")
            is ServerSettingsSavePacket ->
                ActivitySummary(
                    ACTIVITY_SETTINGS,
                    "saved server.properties (${packet.changes.keys.joinToString(", ")})",
                )
            is ConfigSavePacket -> ActivitySummary(ACTIVITY_CONFIGS, configSave(packet))
            is ProfilerActionPacket -> ActivitySummary(ACTIVITY_PROFILER, profilerAction(packet))
            // The approval service writes its own line, naming who was let in.
            is AccessDecisionPacket -> null
            // Revoking is logged where `venus revoke` logs it; subscribing to alerts changes nothing.
            is AccessRevokePacket, is AlertSubscribePacket -> null
            // The chat handler writes its own line, only for messages that were sent.
            is ChatSendPacket -> null
            // A file operation writes its own line once it starts changing files; searching changes nothing.
            is FileTaskStartPacket, is FileTaskCancelPacket, is FileSearchPacket -> null
            else -> if (isReadOnly(type)) null else ActivitySummary(ACTIVITY_SETTINGS, "sent $type")
        }

    private fun isReadOnly(type: String): Boolean = READ_ONLY_SUFFIXES.any { type.endsWith(it) } || type in READ_ONLY_TYPES

    private fun commandText(command: String): String {
        val trimmed = command.trim()
        val first =
            trimmed
                .takeWhile { !it.isWhitespace() }
                .removePrefix("/")
                .substringAfter(':')
                .lowercase()
        // The arguments of these are passwords or codes, so only the command name is kept.
        return if (first in SECRET_COMMANDS) "${trimmed.takeWhile { !it.isWhitespace() }} (arguments hidden)" else trimmed
    }

    private fun fileAction(packet: FileActionPacket): String =
        when (packet.action) {
            "create_file" -> "created file ${packet.path}"
            "create_directory" -> "created folder ${packet.path}"
            "move" -> "moved ${packet.path} to ${packet.destination.orEmpty()}"
            "delete" -> "deleted ${packet.path}"
            else -> "${packet.action} ${packet.path}"
        }

    private fun playerAction(
        viewer: BackendPlayer,
        packet: PlayerActionPacket,
    ): String {
        val name = playerName(viewer, packet.uuid)
        val value = packet.value
        val on =
            (value as? JsonPrimitive)?.booleanOrNull ?: (value as? JsonObject)?.get("value")?.let { (it as? JsonPrimitive)?.booleanOrNull }
        val detail =
            (value as? JsonObject)
                ?.let { listOfNotNull(it.text("reason"), it.text("duration")) }
                ?.takeIf { it.isNotEmpty() }
                ?.joinToString(", ", " (", ")")
                .orEmpty()
        return when (packet.action) {
            "kick" -> "kicked $name"
            "kill" -> "killed $name"
            "heal" -> "healed $name"
            "feed" -> "fed $name"
            "set_whitelisted" -> if (on == false) "removed $name from the whitelist" else "whitelisted $name"
            "set_blocked" -> if (on == false) "unbanned $name" else "banned $name$detail"
            "set_operator" -> if (on == false) "removed operator from $name" else "made $name an operator"
            else -> "${packet.action} $name"
        }
    }

    private fun playerAdd(packet: PlayerAddPacket): String {
        val name = packet.name.trim()
        return when (packet.list) {
            "whitelist" -> "whitelisted $name"
            "operator" -> "made $name an operator"
            else -> "banned $name${banDetail(packet.reason, packet.durationMinutes)}"
        }
    }

    private fun ipBan(packet: IpBanPacket): String =
        if (packet.banned) {
            "banned IP ${packet.ip.trim()}${banDetail(packet.reason, packet.durationMinutes)}"
        } else {
            "unbanned IP ${packet.ip.trim()}"
        }

    private fun banDetail(
        reason: String?,
        minutes: Long?,
    ): String =
        listOfNotNull(reason?.takeIf { it.isNotBlank() }, minutes?.let { "$it minutes" })
            .takeIf { it.isNotEmpty() }
            ?.joinToString(", ", " (", ")")
            .orEmpty()

    private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** The player's name when they are online or the server knows them, else the short uuid. */
    private fun playerName(
        viewer: BackendPlayer,
        uuid: String,
    ): String {
        val id = runCatching { UUID.fromString(uuid) }.getOrNull() ?: return uuid.take(SHORT_UUID)
        platform.player(id)?.let { return it.name }
        val known =
            runCatching {
                platform
                    .players()
                    .detail(viewer, id)
                    ?.player
                    ?.name
            }.getOrNull()
        return known?.takeIf { it.isNotBlank() } ?: uuid.take(SHORT_UUID)
    }

    private fun addonAction(packet: AddonActionPacket): String {
        val what = listOfNotNull(packet.file, packet.projectId, packet.versionId).firstOrNull() ?: "an addon"
        val version =
            if (packet.file == null) {
                packet.versionId
                    ?.takeIf { it != what }
                    ?.let { " $it" }
                    .orEmpty()
            } else {
                ""
            }
        return when (packet.action) {
            "install" -> "installed $what$version"
            "update" -> "updated $what$version"
            "remove" -> "removed $what"
            else -> "${packet.action} $what"
        }
    }

    private fun ruleAction(packet: EventRuleActionPacket): String {
        val name = ruleName(packet.ruleId) ?: packet.ruleId
        return when (packet.action) {
            "delete" -> "deleted rule $name"
            "enable" -> "enabled rule $name"
            "disable" -> "disabled rule $name"
            "run" -> "ran rule $name"
            else -> "${packet.action} rule $name"
        }
    }

    private fun backupAction(packet: BackupActionPacket): String =
        when (packet.action) {
            "start" -> "started backup"
            "delete" -> "deleted backup ${packet.name}"
            "keep" -> "kept backup ${packet.name}"
            "unkeep" -> "unkept backup ${packet.name}"
            "restore" -> "asked to restore backup ${packet.name}"
            "restore_cancel" -> "cancelled the restore"
            "restore_dismiss" -> "dismissed the restore result"
            else -> "${packet.action} backup ${packet.name}".trim()
        }

    private fun configSave(packet: ConfigSavePacket): String {
        val keys = packet.changes.map { it.path.joinToString(".") }
        return "saved ${packet.path} (${keys.joinToString(", ")})"
    }

    private fun profilerAction(packet: ProfilerActionPacket): String =
        when (packet.action) {
            "start" -> "started a profile" + if (packet.durationSeconds > 0) " (${packet.durationSeconds}s)" else ""
            "stop" -> "stopped the profile"
            "cancel" -> "cancelled the profile"
            "heap" -> "took a heap summary"
            else -> "${packet.action} the profiler"
        }

    private companion object {
        const val SHORT_UUID = 8
        val READ_ONLY_SUFFIXES = listOf("_get", "_subscribe", "_list")
        val READ_ONLY_TYPES =
            setOf("addon_search", "file_download_start", "command_complete", "server_log_read", "server_log_cancel")
        val SECRET_COMMANDS =
            setOf("login", "l", "register", "reg", "changepassword", "cp", "unregister", "passwd", "password", "setpassword", "2fa")
    }
}
