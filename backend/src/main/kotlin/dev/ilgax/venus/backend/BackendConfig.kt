package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EventLimits

data class BackendConfig(
    val maxUsers: Int = DEFAULT_MAX_USERS,
    val authTimeoutSeconds: Int = DEFAULT_AUTH_TIMEOUT_SECONDS,
    val files: BackendFileConfig = BackendFileConfig(),
    val addons: BackendAddonConfig = BackendAddonConfig(),
    val events: BackendEventConfig = BackendEventConfig(),
    val backups: BackendBackupConfig = BackendBackupConfig(),
) {
    /**
     * The configured file roots plus a read-only Backups root for the backups folder, unless a configured
     * root already uses that id or folder.
     */
    fun fileRoots(): List<BackendFileRoot> {
        val folder = backups.directory.trim().trimEnd('/', '\\')
        if (files.roots.any { it.id == BACKUPS_ROOT_ID || it.path.trim().trimEnd('/', '\\') == folder }) return files.roots
        return files.roots + BackendFileRoot(BACKUPS_ROOT_ID, "Backups", backups.directory, BackendFileRootMode.READ_ONLY)
    }

    init {
        require(maxUsers in 1..MAX_USERS_LIMIT) { "maxUsers must be in 1..$MAX_USERS_LIMIT" }
        require(authTimeoutSeconds in 1..MAX_AUTH_TIMEOUT_LIMIT) { "authTimeoutSeconds must be in 1..$MAX_AUTH_TIMEOUT_LIMIT" }
    }

    companion object {
        const val DEFAULT_MAX_USERS = 1
        const val DEFAULT_AUTH_TIMEOUT_SECONDS = 60
        const val MAX_USERS_LIMIT = 100
        const val MAX_AUTH_TIMEOUT_LIMIT = 600
        const val BACKUPS_ROOT_ID = "backups"
    }
}

enum class BackendFileRootMode {
    READ_ONLY,
    READ_WRITE,
}

data class BackendFileRoot(
    val id: String,
    val label: String,
    val path: String,
    val mode: BackendFileRootMode,
) {
    init {
        require(id.matches(Regex("[a-zA-Z0-9_-]{1,64}"))) { "file root id is invalid" }
        require(label.isNotBlank() && label.length <= 64) { "file root label is invalid" }
        require(path.isNotBlank()) { "file root path must not be blank" }
    }
}

data class BackendFileConfig(
    val roots: List<BackendFileRoot> = emptyList(),
    val reservedFreeBytes: Long = DEFAULT_RESERVED_FREE_BYTES,
    val maxConcurrentTransfers: Int = DEFAULT_MAX_CONCURRENT_TRANSFERS,
    val idleTimeoutSeconds: Int = DEFAULT_IDLE_TIMEOUT_SECONDS,
    /** Whether approved clients may add, edit and remove roots inside the server folder from the panel. */
    val clientSetup: Boolean = true,
) {
    init {
        require(roots.map { it.id }.distinct().size == roots.size) { "file root ids must be unique" }
        require(reservedFreeBytes >= 0) { "reservedFreeBytes must be non-negative" }
        require(maxConcurrentTransfers in 1..8) { "maxConcurrentTransfers must be in 1..8" }
        require(idleTimeoutSeconds in 5..600) { "idleTimeoutSeconds must be in 5..600" }
    }

    companion object {
        const val DEFAULT_RESERVED_FREE_BYTES = 1_073_741_824L
        const val DEFAULT_MAX_CONCURRENT_TRANSFERS = 2
        const val DEFAULT_IDLE_TIMEOUT_SECONDS = 30
    }
}

/** The Plugins / Mods page. Browsing always works; [install] lets approved clients add, update and remove jars. */
data class BackendAddonConfig(
    val install: Boolean = true,
)

/** The Events page. [webhooks] maps a name rules can pick to its URL, which never leaves the server. */
data class BackendEventConfig(
    val webhooks: Map<String, String> = emptyMap(),
    /** `events.limits`; values outside 1 to [EventLimits.HARD] are pulled back in when used. */
    val limits: EventLimits = EventLimits(),
    /** `events.web`, the server for web request triggers. */
    val web: BackendEventWebConfig = BackendEventWebConfig(),
) {
    companion object {
        /** Whether [url] can be a webhook: http or https, with a host. */
        fun isWebhookUrl(url: String): Boolean =
            runCatching { java.net.URI(url) }
                .getOrNull()
                ?.let { (it.scheme == "https" || it.scheme == "http") && !it.host.isNullOrBlank() } == true
    }
}

/** Where web requests can start rules. Port 0 turns it off; [token] is a secret and is never logged. */
data class BackendEventWebConfig(
    val port: Int = 0,
    val address: String = DEFAULT_ADDRESS,
    val token: String = "",
) {
    override fun toString(): String = "BackendEventWebConfig(port=$port, address=$address)"

    companion object {
        const val DEFAULT_ADDRESS = "127.0.0.1"
    }
}

/** The Backups page. [directory] is where the zips go, relative to the server folder unless absolute. */
data class BackendBackupConfig(
    val directory: String = DEFAULT_DIRECTORY,
) {
    init {
        require(directory.isNotBlank()) { "the backups directory must not be blank" }
    }

    companion object {
        const val DEFAULT_DIRECTORY = "backups"
    }
}
