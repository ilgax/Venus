package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.isEventRuleId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileTime
import kotlin.random.Random

/** What events.json holds. */
internal data class EventData(
    val rules: List<EventRule> = emptyList(),
    val blocks: List<EventBlockDef> = emptyList(),
)

/**
 * The rules and own blocks in Venus's events.json. The file can also be edited by hand (or in the panel's Files
 * page), so it is re-read whenever it changes on disk. A file that can't be read is never
 * overwritten: saving fails until it is fixed.
 */

internal class EventStore(
    private val file: Path,
    private val logger: BackendLogger,
) {
    @Serializable
    private data class EventsFile(
        val version: Int = 1,
        val rules: List<EventRule> = emptyList(),
        val blocks: List<EventBlockDef> = emptyList(),
    )

    /** Why events.json couldn't be read, or null when it was fine. */
    @Volatile
    var loadError: String? = null
        private set

    private var loaded = false
    private var modified: FileTime? = null

    /** What is on disk when the file changed since the last call (or on the first), otherwise null. */
    @Synchronized
    fun loadIfChanged(): EventData? {
        val exists = Files.isRegularFile(file)
        val mtime = if (exists) runCatching { Files.getLastModifiedTime(file) }.getOrNull() else null
        if (loaded && mtime == modified) return null
        loaded = true
        modified = mtime
        if (!exists) {
            loadError = null
            return EventData()
        }
        return try {
            val decoded = JSON.decodeFromString(EventsFile.serializer(), Files.readString(file))
            if (loadError != null) logger.info("Venus events.json is readable again.")
            loadError = null
            EventData(
                withUsableIds(decoded.rules, { it.id }) { rule, id -> rule.copy(id = id) },
                withUsableIds(decoded.blocks, { it.id }) { block, id -> block.copy(id = id) },
            )
        } catch (e: Exception) {
            val reason =
                e.message
                    ?.lineSequence()
                    ?.firstOrNull()
                    ?.take(160) ?: e.javaClass.simpleName
            loadError = "events.json can't be read ($reason). Fix it in Files; rules keep running as last loaded."
            logger.warning("Venus could not read ${file.fileName}: $reason")
            null
        }
    }

    @Synchronized
    fun save(data: EventData) {
        loadError?.let { throw IllegalStateException(it) }
        Files.createDirectories(file.parent)
        val temporary = file.resolveSibling("${file.fileName}.tmp")
        Files.writeString(
            temporary,
            JSON.encodeToString(EventsFile.serializer(), EventsFile(rules = data.rules, blocks = data.blocks)) + "\n",
        )
        try {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
        }
        modified = runCatching { Files.getLastModifiedTime(file) }.getOrNull()
        loaded = true
    }

    /** Hand-written entries may lack an id or repeat one; give those a fresh id so the panel can address them. */
    private fun <T> withUsableIds(
        entries: List<T>,
        idOf: (T) -> String,
        withId: (T, String) -> T,
    ): List<T> {
        val seen = mutableSetOf<String>()
        return entries.map { entry ->
            if (isEventRuleId(idOf(entry)) && seen.add(idOf(entry))) {
                entry
            } else {
                withId(entry, newId(seen + entries.map(idOf))).also { seen += idOf(it) }
            }
        }
    }

    companion object {
        const val FILE_NAME = "events.json"

        private val JSON =
            Json {
                prettyPrint = true
                ignoreUnknownKeys = true
            }

        private const val ID_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"

        fun newId(taken: Collection<String>): String {
            while (true) {
                val id = (1..8).map { ID_CHARS[Random.nextInt(ID_CHARS.length)] }.joinToString("")
                if (id !in taken) return id
            }
        }
    }
}
