package dev.ilgax.venus.client.ui.module

import dev.ilgax.venus.client.ui.profile.UiProfile
import dev.ilgax.venus.client.ui.profile.UiProfileController
import dev.ilgax.venus.protocol.AddonProjectPacket
import dev.ilgax.venus.protocol.BackupSettings
import dev.ilgax.venus.protocol.EventRule

data class UiScreenServices(
    val sendConsoleCommand: (String) -> Unit,
    val subscribeLogs: () -> Unit,
    val requestPlayerList: () -> Unit,
    val requestPlayerDetail: (String) -> Unit,
    val sendPlayerAction: (String, String, Any?) -> String,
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
    val openEditor: (UiProfile) -> Unit = {},
    val addons: AddonServices = AddonServices(),
    val events: EventServices = EventServices(),
    val profiler: ProfilerServices = ProfilerServices(),
    val backups: BackupServices = BackupServices(),
    val serverSettings: ServerSettingsServices = ServerSettingsServices(),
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
    /** action (start, delete, keep, unkeep), backup file name */
    val action: (String, String) -> String = { _, _ -> "" },
)

/** Requests for the Server Settings page. Each returns the request id it sent. */
data class ServerSettingsServices(
    val request: () -> String = { "" },
    /** changed keys and their new values, the file's modified time they were loaded at */
    val save: (Map<String, String>, Long) -> String = { _, _ -> "" },
)
