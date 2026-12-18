package dev.ilgax.venus.client.ui.profile

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Where the player left the panel on each server: the page that was open and the size it was dragged
 * to. Kept on this PC in [file], apart from the UI profiles, so sharing a profile shares neither.
 * Lists always start at the top; their scroll positions are not kept.
 */
class PanelPlaces(
    private val file: File,
) {
    @Serializable
    data class Place(
        val page: String? = null,
        /** The panel's share of the window, 0.25 to 1; null follows the profile. */
        val width: Float? = null,
        val height: Float? = null,
    )

    @Serializable
    private data class Saved(
        val servers: Map<String, Place> = emptyMap(),
    )

    private val json =
        Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }

    private val places: LinkedHashMap<String, Place> by lazy {
        val saved = runCatching { json.decodeFromString(Saved.serializer(), file.readText()) }.getOrDefault(Saved())
        LinkedHashMap(saved.servers)
    }

    /** The place kept for the server at [address]; null off a server or on a first visit. */
    fun of(address: String?): Place? {
        val place = places[key(address) ?: return null] ?: return null
        return place.copy(width = place.width?.coerceIn(MIN_SHARE, 1f), height = place.height?.coerceIn(MIN_SHARE, 1f))
    }

    /** Changes what is kept for the server at [address] and saves it. Does nothing off a server. */
    fun remember(
        address: String?,
        change: (Place) -> Place,
    ) {
        val key = key(address) ?: return
        val before = places[key]
        val after = change(before ?: Place())
        if (after == before) return
        // The server used last goes to the end, so the oldest ones are dropped first.
        places.remove(key)
        places[key] = after
        while (places.size > MAX_SERVERS) places.remove(places.keys.first())
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(Saved.serializer(), Saved(places)))
        }
    }

    private fun key(address: String?): String? = address?.let(UiProfileStore::canonicalServerAddress)

    companion object {
        const val FILE_NAME = "ui-places.json"
        const val MIN_SHARE = 0.25f
        const val MAX_SERVERS = 100
    }
}
