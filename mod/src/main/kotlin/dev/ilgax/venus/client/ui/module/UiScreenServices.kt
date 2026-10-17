package dev.ilgax.venus.client.ui.module

import dev.ilgax.venus.client.ui.profile.UiProfile
import dev.ilgax.venus.client.ui.profile.UiProfileController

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
)
