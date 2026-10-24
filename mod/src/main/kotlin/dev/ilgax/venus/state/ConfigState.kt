package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.ConfigContentPacket
import dev.ilgax.venus.protocol.ConfigFilesPacket
import dev.ilgax.venus.protocol.ConfigResultPacket
import dev.ilgax.venus.protocol.ConfigValue

/**
 * What the Plugins / Mods tab of Server Settings knows: the config files the server offers, the open file's
 * values (gathered page by page), and the answer to the last save.
 */
object ConfigState {
    @Volatile
    var files: ConfigFilesView = ConfigFilesView()
        private set

    @Volatile
    var content: ConfigContentView = ConfigContentView()
        private set

    @Volatile
    var result: ConfigResultPacket? = null
        private set

    private val lock = Any()

    fun beginFiles(requestId: String) {
        synchronized(lock) {
            files = files.copy(requestId = requestId, error = null)
        }
    }

    fun updateFiles(packet: ConfigFilesPacket) {
        synchronized(lock) {
            if (packet.requestId != files.requestId) return
            files = ConfigFilesView(packet.requestId, packet)
        }
    }

    /** A read of [path] from [offset]; offset 0 starts the file over. */
    fun beginContent(
        path: String,
        requestId: String,
        offset: Int,
    ) {
        synchronized(lock) {
            content =
                if (offset == 0 || content.path != path) {
                    ConfigContentView(path, requestId, waiting = true)
                } else {
                    content.copy(requestId = requestId, waiting = true)
                }
        }
    }

    fun updateContent(packet: ConfigContentPacket) {
        synchronized(lock) {
            val current = content
            if (packet.requestId != current.requestId || packet.path != current.path) return
            content =
                when {
                    packet.problem != null -> current.copy(waiting = false, problem = packet.problem, next = null, complete = true)
                    packet.offset != current.values.size -> current.copy(waiting = false)
                    // The file changed between pages: what was gathered no longer fits together.
                    packet.offset > 0 && packet.modifiedAt != current.modifiedAt ->
                        current.copy(
                            waiting = false,
                            next = null,
                            complete = true,
                            problem = "The file changed while it loaded. Reload it.",
                        )
                    else ->
                        current.copy(
                            waiting = false,
                            modifiedAt = packet.modifiedAt,
                            values = current.values + packet.values,
                            total = packet.total,
                            next = packet.next,
                            complete = packet.next == null,
                        )
                }
        }
    }

    fun updateResult(packet: ConfigResultPacket) {
        synchronized(lock) {
            result = packet
        }
    }

    /** A request the server couldn't answer: fail whatever was waiting on it. */
    fun updateError(
        requestId: String,
        message: String,
    ) {
        synchronized(lock) {
            when (requestId) {
                files.requestId -> files = files.copy(error = message)
                content.requestId -> content = content.copy(waiting = false, next = null, complete = true, error = message)
                else -> result = ConfigResultPacket("config_result", requestId, "", false, message)
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            files = ConfigFilesView()
            content = ConfigContentView()
            result = null
        }
    }
}

data class ConfigFilesView(
    val requestId: String? = null,
    val packet: ConfigFilesPacket? = null,
    val error: String? = null,
)

data class ConfigContentView(
    val path: String? = null,
    /** The last page asked for. */
    val requestId: String? = null,
    val waiting: Boolean = false,
    val modifiedAt: Long = 0,
    val values: List<ConfigValue> = emptyList(),
    val total: Int = 0,
    /** The next page to ask for, while the file isn't complete. */
    val next: Int? = null,
    val complete: Boolean = false,
    val problem: String? = null,
    val error: String? = null,
)
