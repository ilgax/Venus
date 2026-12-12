package dev.ilgax.venus.state

data class FileTransferView(
    val transferId: String,
    val direction: String,
    val path: String,
    val transferredBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
    val status: String,
    val message: String = "",
)

data class FileEditorState(
    val rootId: String,
    val path: String,
    val content: String,
    val sha256: String,
)
