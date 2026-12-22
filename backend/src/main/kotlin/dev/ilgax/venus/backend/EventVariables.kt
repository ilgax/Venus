package dev.ilgax.venus.backend

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * The variables Events rules set: server-wide ones (`coins`) and ones kept per player (`player.coins`,
 * stored by the player's name in lower case). They live in event_variables.json in Venus's data folder,
 * so they survive restarts; changes are written at most once a second by [flush]. A variable nobody has
 * set reads as empty. Lists live in the same file under the same kind of names, apart from the variables.
 */
internal class EventVariables(
    private val file: Path,
    private val logger: BackendLogger,
) {
    @Serializable
    private data class VariablesFile(
        val server: Map<String, String> = emptyMap(),
        val players: Map<String, Map<String, String>> = emptyMap(),
        val lists: Map<String, List<String>> = emptyMap(),
        @SerialName("player_lists") val playerLists: Map<String, Map<String, List<String>>> = emptyMap(),
    )

    private val server = LinkedHashMap<String, String>()
    private val players = LinkedHashMap<String, LinkedHashMap<String, String>>()
    private val lists = LinkedHashMap<String, MutableList<String>>()
    private val playerLists = LinkedHashMap<String, LinkedHashMap<String, MutableList<String>>>()
    private var loaded = false
    private var dirty = false

    /** [name] is `coins` or `player.coins`; [player] is whose per-player value to read. */
    @Synchronized
    fun get(
        name: String,
        player: String,
    ): String {
        load()
        val own = name.removePrefix(PLAYER_PREFIX)
        return if (own != name) {
            players[player.lowercase()]?.get(own).orEmpty()
        } else {
            server[name].orEmpty()
        }
    }

    /** Sets [name] (see [get]) to [value]; returns why it couldn't, e.g. no {player} for a per-player variable. */
    @Synchronized
    fun set(
        name: String,
        player: String,
        value: String,
    ): String? {
        load()
        val own = name.removePrefix(PLAYER_PREFIX)
        val stored = value.take(MAX_VALUE)
        if (own != name) {
            if (player.isBlank()) return "$name needs a player, and this trigger has none."
            val key = player.lowercase()
            val values = players[key]
            if (values == null && players.size >= MAX_PLAYERS) return "Venus keeps variables for at most $MAX_PLAYERS players."
            val target = values ?: LinkedHashMap<String, String>().also { players[key] = it }
            if (own !in target && target.size >= MAX_PER_PLAYER) return "A player can have at most $MAX_PER_PLAYER variables."
            target[own] = stored
        } else {
            if (name !in server && server.size >= MAX_SERVER) return "The server can have at most $MAX_SERVER variables."
            server[name] = stored
        }
        dirty = true
        return null
    }

    /** A copy of the list [name] (`rewards` or `player.quests`); empty when nobody added to it. */
    @Synchronized
    fun list(
        name: String,
        player: String,
    ): List<String> {
        load()
        val own = name.removePrefix(PLAYER_PREFIX)
        val items = if (own != name) playerLists[player.lowercase()]?.get(own) else lists[name]
        return items?.toList().orEmpty()
    }

    /** Appends [value] to the list [name]; returns why it couldn't. */
    @Synchronized
    fun addToList(
        name: String,
        player: String,
        value: String,
    ): String? {
        load()
        val own = name.removePrefix(PLAYER_PREFIX)
        val owner: LinkedHashMap<String, MutableList<String>>
        if (own != name) {
            if (player.isBlank()) return "$name needs a player, and this trigger has none."
            val key = player.lowercase()
            if (key !in playerLists && playerLists.size >= MAX_PLAYERS) return "Venus keeps lists for at most $MAX_PLAYERS players."
            owner = playerLists[key] ?: LinkedHashMap()
            if (own !in owner && owner.size >= MAX_LISTS_PER_PLAYER) return "A player can have at most $MAX_LISTS_PER_PLAYER lists."
            playerLists[key] = owner
        } else {
            if (name !in lists && lists.size >= MAX_SERVER_LISTS) return "The server can have at most $MAX_SERVER_LISTS lists."
            owner = lists
        }
        val items = owner.getOrPut(own) { mutableListOf() }
        if (items.size >= MAX_LIST_ITEMS) return "A list can hold at most $MAX_LIST_ITEMS items."
        items += value.take(MAX_VALUE)
        dirty = true
        return null
    }

    /** Removes the item at [position] (from 1) of the list [name]; returns why it couldn't. */
    @Synchronized
    fun removeFromList(
        name: String,
        player: String,
        position: Int,
    ): String? {
        load()
        val own = name.removePrefix(PLAYER_PREFIX)
        if (own != name && player.isBlank()) return "$name needs a player, and this trigger has none."
        val owner = if (own != name) playerLists[player.lowercase()] else lists
        val items = owner?.get(own)
        if (items == null || position !in 1..items.size) return "$name has no item $position."
        items.removeAt(position - 1)
        if (items.isEmpty()) owner.remove(own)
        dirty = true
        return null
    }

    /** Empties the list [name]; returns why it couldn't. */
    @Synchronized
    fun clearList(
        name: String,
        player: String,
    ): String? {
        load()
        val own = name.removePrefix(PLAYER_PREFIX)
        if (own != name && player.isBlank()) return "$name needs a player, and this trigger has none."
        val owner = if (own != name) playerLists[player.lowercase()] else lists
        if (owner?.remove(own) != null) dirty = true
        return null
    }

    /** Writes the variables when they changed since the last write. */
    @Synchronized
    fun flush() {
        if (!dirty) return
        dirty = false
        try {
            Files.createDirectories(file.parent)
            val temporary = file.resolveSibling("${file.fileName}.tmp")
            Files.writeString(
                temporary,
                JSON.encodeToString(
                    VariablesFile.serializer(),
                    VariablesFile(server, players, lists, playerLists.filterValues { it.isNotEmpty() }),
                ) +
                    "\n",
            )
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            logger.warning("Venus could not save ${file.fileName}", e)
        }
    }

    private fun load() {
        if (loaded) return
        loaded = true
        if (!Files.isRegularFile(file)) return
        try {
            val decoded = JSON.decodeFromString(VariablesFile.serializer(), Files.readString(file))
            server.putAll(decoded.server)
            decoded.players.forEach { (player, values) -> players[player] = LinkedHashMap(values) }
            decoded.lists.forEach { (name, items) -> lists[name] = items.toMutableList() }
            decoded.playerLists.forEach { (player, own) ->
                playerLists[player] = LinkedHashMap(own.mapValues { it.value.toMutableList() })
            }
        } catch (e: Exception) {
            // Kept aside rather than overwritten, so a hand edit gone wrong can be recovered.
            logger.warning("Venus could not read ${file.fileName}; starting with no variables", e)
            runCatching { Files.move(file, file.resolveSibling("${file.fileName}.broken"), StandardCopyOption.REPLACE_EXISTING) }
        }
    }

    companion object {
        const val FILE_NAME = "event_variables.json"
        const val PLAYER_PREFIX = "player."
        private const val MAX_VALUE = 256
        private const val MAX_SERVER = 256
        private const val MAX_PER_PLAYER = 64
        private const val MAX_PLAYERS = 10_000
        private const val MAX_SERVER_LISTS = 100
        private const val MAX_LISTS_PER_PLAYER = 16
        private const val MAX_LIST_ITEMS = 500

        private val JSON =
            Json {
                prettyPrint = true
                ignoreUnknownKeys = true
            }
    }
}
