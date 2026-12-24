package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.protocol.DEFAULT_ALERT_TPS
import dev.ilgax.venus.protocol.MAX_ALERT_TPS
import dev.ilgax.venus.protocol.MIN_ALERT_TPS
import dev.ilgax.venus.state.AlertKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path

/** Which alerts this player wants while the panel is closed. Stored in `config/venus/alerts.json`. */
internal object AlertSettings {
    @Serializable
    private data class Settings(
        val accessRequests: Boolean = true,
        val lowTps: Boolean = true,
        val failedBackups: Boolean = true,
        /** TPS under this for 30 seconds is low. */
        val tpsThreshold: Int = DEFAULT_ALERT_TPS,
    )

    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }
    private var current = Settings()
    private var loaded = false

    val tpsThreshold: Int
        get() {
            ensureLoaded()
            return current.tpsThreshold
        }

    fun isOn(kind: AlertKind): Boolean {
        ensureLoaded()
        return when (kind) {
            AlertKind.ACCESS -> current.accessRequests
            AlertKind.LOW_TPS -> current.lowTps
            AlertKind.BACKUP_FAILED -> current.failedBackups
        }
    }

    fun set(
        kind: AlertKind,
        on: Boolean,
    ) {
        ensureLoaded()
        save(
            when (kind) {
                AlertKind.ACCESS -> current.copy(accessRequests = on)
                AlertKind.LOW_TPS -> current.copy(lowTps = on)
                AlertKind.BACKUP_FAILED -> current.copy(failedBackups = on)
            },
        )
    }

    fun setTpsThreshold(next: Int) {
        ensureLoaded()
        save(current.copy(tpsThreshold = next.coerceIn(MIN_ALERT_TPS, MAX_ALERT_TPS)))
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val saved = runCatching { json.decodeFromString(Settings.serializer(), Files.readString(file())) }.getOrDefault(Settings())
        current = saved.copy(tpsThreshold = saved.tpsThreshold.coerceIn(MIN_ALERT_TPS, MAX_ALERT_TPS))
    }

    private fun save(next: Settings) {
        if (next == current) return
        current = next
        runCatching {
            val target = file()
            Files.createDirectories(target.parent)
            Files.writeString(target, json.encodeToString(Settings.serializer(), next))
        }
    }

    /** Test hook: forget the loaded value so the next read reads the file again. */
    internal fun resetForTest() {
        loaded = false
        current = Settings()
    }

    private fun file(): Path =
        UiRuntime
            .gameDirectory()
            .resolve("config")
            .resolve("venus")
            .resolve("alerts.json")
}
