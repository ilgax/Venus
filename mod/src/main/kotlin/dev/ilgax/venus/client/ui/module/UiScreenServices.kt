package dev.ilgax.venus.client.ui.module

import dev.ilgax.venus.client.ui.profile.PanelPlaces
import dev.ilgax.venus.client.ui.profile.UiProfile
import dev.ilgax.venus.client.ui.profile.UiProfileController
import dev.ilgax.venus.protocol.AddonProjectPacket
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.ConfigChange
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.state.FileTaskRequest

data class UiScreenServices(
    val sendConsoleCommand: (String) -> Unit,
    /** Asks the server how a typed command could go on; the request id, or "" when it can't. */
    val requestCompletions: (String) -> String = { "" },
    val subscribeLogs: () -> Unit,
    val requestPlayerList: () -> Unit,
    val requestPlayerDetail: (String) -> Unit,
    val sendPlayerAction: (String, String, Any?) -> String,
    /** name, list (whitelist, ban or operator), reason */
    val sendPlayerAdd: (String, String, String?) -> String = { _, _, _ -> "" },
    val subscribeStats: () -> Unit,
    val requestFileRoots: () -> String,
    val saveFileRoot: (String, String?, String, String, Boolean) -> String = { _, _, _, _, _ -> error("Root setup is unavailable") },
    val requestFileList: (root: String, path: String, offset: Int, after: String?) -> String,
    val sendFileAction: (String, String, String, String?, Boolean) -> String,
    val uploadFile: (String, String, String, Boolean) -> String,
    val downloadFile: (String, String, String, Boolean) -> String,
    val openFileEditor: (String, String) -> String,
    val saveEditedFile: (String, String, String, String, Boolean) -> String,
    val cancelFileTransfer: (String) -> Unit,
    val profiles: UiProfileController,
    /** Where the panel was left on each server; null keeps nothing. */
    val places: PanelPlaces? = null,
    val openEditor: (UiProfile) -> Unit = {},
    /** The low-TPS alert threshold changed in the settings. */
    val alertThresholdChanged: () -> Unit = {},
    val addons: AddonServices = AddonServices(),
    val events: EventServices = EventServices(),
    val profiler: ProfilerServices = ProfilerServices(),
    val backups: BackupServices = BackupServices(),
    val activity: ActivityServices = ActivityServices(),
    val access: AccessServices = AccessServices(),
    val serverSettings: ServerSettingsServices = ServerSettingsServices(),
    val configFiles: ConfigFileServices = ConfigFileServices(),
    val serverLists: ServerListServices = ServerListServices(),
    /** request id, range in seconds, points wanted */
    val requestStatHistory: (String, Int, Int) -> Unit = { _, _, _ -> },
    val chat: ChatServices = ChatServices(),
    val serverLogs: ServerLogServices = ServerLogServices(),
    val fileTools: FileToolServices = FileToolServices(),
)

/** Requests for the Players page's list tabs. Each returns the request id it sent. */
data class ServerListServices(
    /** list, query, sort, ascending, offset */
    val request: (String, String, String, Boolean, Int) -> String = { _, _, _, _, _ -> "" },
    val setWhitelist: (Boolean) -> String = { "" },
    /** ip, banned, reason, minutes */
    val ipBan: (String, Boolean, String?, Long?) -> String = { _, _, _, _ -> "" },
    /** name, list (whitelist, ban or operator), reason, ban minutes */
    val add: (String, String, String?, Long?) -> String = { _, _, _, _ -> "" },
)

/** Requests for the Console page's Chat tab. */
data class ChatServices(
    val subscribe: () -> Unit = {},
    /** the message; returns the request id */
    val send: (String) -> String = { "" },
)

/** Requests for the Console page's Logs tab. Each but [cancel] returns the request id it sent. */
data class ServerLogServices(
    val requestFiles: () -> String = { "" },
    val read: (LogReadRequest) -> String = { "" },
    /** request id */
    val cancel: (String) -> Unit = {},
)

/** Which lines of a log file are wanted; with neither [from] nor [before], the last ones. */
data class LogReadRequest(
    val file: String,
    val from: Int? = null,
    val before: Int? = null,
    val level: Int = 0,
    val query: String = "",
    /** The whole report, to put on the clipboard. */
    val copy: Boolean = false,
)

/** Requests for the Files page's copy, move, zip, unzip, delete and search. */
data class FileToolServices(
    /** Returns the request id it sent. */
    val start: (FileTaskRequest) -> String = { "" },
    val cancel: (String) -> Unit = {},
    /** root, folder, text, mode; returns the request id it sent. */
    val search: (String, String, String, String) -> String = { _, _, _, _ -> "" },
)

/** Requests for the Plugins / Mods page. Each returns the request id it sent. */
data class AddonServices(
    val requestInfo: () -> String = { "" },
    /** query, sort, allVersions, source, append */
    val search: (String, String, Boolean, String, Boolean) -> String = { _, _, _, _, _ -> "" },
    val requestVersions: (AddonProjectPacket, Boolean) -> String = { _, _ -> "" },
    val requestInstalled: (Boolean) -> String = { "" },
    /** action, projectId, versionId, file, source */
    val action: (String, String?, String?, String?, String) -> String = { _, _, _, _, _ -> "" },
)

/** Requests for the Events page. Each returns the request id it sent. */
data class EventServices(
    val requestRules: () -> String = { "" },
    val requestHistory: () -> String = { "" },
    val save: (EventRule) -> String = { "" },
    /** action (delete, enable, disable, run), rule id */
    val action: (String, String) -> String = { _, _ -> "" },
    val requestBlocks: () -> String = { "" },
    val saveBlock: (EventBlockDef) -> String = { "" },
    /** block id */
    val deleteBlock: (String) -> String = { "" },
)

/** Requests for the Profiler page. Each returns the request id it sent. */
data class ProfilerServices(
    val requestStatus: () -> String = { "" },
    /** action (start, stop, cancel, heap), duration seconds (0 until stopped), only spikes, save to file */
    val action: (String, Int, Boolean, Boolean) -> String = { _, _, _, _ -> "" },
)

/** Requests for the Backups page. Each returns the request id it sent. */
data class BackupServices(
    val requestStatus: () -> String = { "" },
    val saveSettings: (BackupSettings) -> String = { "" },
    /** action (start, delete, keep, unkeep, restore, restore_cancel, restore_dismiss), backup file name */
    val action: (String, String) -> String = { _, _ -> "" },
    /** Asks what restoring the backup file would replace. */
    val restorePreview: (String) -> String = { "" },
)

/** Requests for the Activity page. */
data class ActivityServices(
    /** before id (null for the newest), search text, categories separated by commas (empty for all); returns the request id */
    val request: (Long?, String, String) -> String = { _, _, _ -> "" },
)

/** Requests for the Access page. Each returns the request id it sent. */
data class AccessServices(
    val request: () -> String = { "" },
    /** request id (the player's UUID), allow */
    val decide: (String, Boolean) -> String = { _, _ -> "" },
    val requestKeys: () -> String = { "" },
    /** key fingerprint */
    val revoke: (String) -> String = { "" },
)

/** Requests for the Server Settings page. Each returns the request id it sent. */
data class ServerSettingsServices(
    val request: () -> String = { "" },
    /** changed keys and their new values, the file's modified time they were loaded at */
    val save: (Map<String, String>, Long) -> String = { _, _ -> "" },
)

/** Requests for the Plugins / Mods tab of Server Settings. Each returns the request id it sent. */
data class ConfigFileServices(
    val requestFiles: () -> String = { "" },
    /** file path, offset of the first value wanted */
    val read: (String, Int) -> String = { _, _ -> "" },
    /** file path, modified time it was read at, changes */
    val save: (String, Long, List<ConfigChange>) -> String = { _, _, _ -> "" },
)
