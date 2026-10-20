package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.ADDON_SOURCE_MODRINTH
import dev.ilgax.venus.protocol.AddonActionResultPacket
import dev.ilgax.venus.protocol.AddonErrorPacket
import dev.ilgax.venus.protocol.AddonGalleryImagePacket
import dev.ilgax.venus.protocol.AddonInfoPacket
import dev.ilgax.venus.protocol.AddonInstalledEntryPacket
import dev.ilgax.venus.protocol.AddonInstalledPacket
import dev.ilgax.venus.protocol.AddonProjectPacket
import dev.ilgax.venus.protocol.AddonSearchResultPacket
import dev.ilgax.venus.protocol.AddonVersionPacket
import dev.ilgax.venus.protocol.AddonVersionsPacket

/** What the Plugins / Mods page knows: the server's loader, search results, versions and the installed jars. */
object AddonState {
    @Volatile
    var info: AddonInfoPacket? = null
        private set

    @Volatile
    var infoError: String? = null
        private set

    @Volatile
    var search: AddonSearchView = AddonSearchView()
        private set

    @Volatile
    var versions: AddonVersionsView? = null
        private set

    @Volatile
    var installed: AddonInstalledView = AddonInstalledView()
        private set

    @Volatile
    var actionResult: AddonActionResultPacket? = null
        private set

    /** Changes waiting for a server restart, from the newest packet that carried the count. */
    @Volatile
    var pendingChanges: Int = 0
        private set

    private var infoRequestId: String? = null
    private val lock = Any()

    fun beginInfo(requestId: String) {
        synchronized(lock) {
            infoRequestId = requestId
            infoError = null
        }
    }

    fun updateInfo(packet: AddonInfoPacket) {
        synchronized(lock) {
            if (packet.requestId != infoRequestId) return
            info = packet
            pendingChanges = packet.pendingChanges
        }
    }

    fun beginSearch(
        requestId: String,
        query: String,
        sort: String,
        allVersions: Boolean,
        source: String,
        append: Boolean,
    ) {
        synchronized(lock) {
            search =
                if (append) {
                    search.copy(requestId = requestId, loading = true, error = null)
                } else {
                    AddonSearchView(requestId, query, sort, allVersions, source = source, loading = true)
                }
        }
    }

    fun updateSearch(packet: AddonSearchResultPacket) {
        synchronized(lock) {
            val current = search
            if (packet.requestId != current.requestId) return
            val hits = if (packet.offset == 0) packet.hits else (current.hits + packet.hits).distinctBy { it.projectId }
            search = current.copy(hits = hits, total = packet.total, nextOffset = packet.nextOffset, loading = false, error = null)
        }
    }

    /** Marks a project installed in the current results, after the server installed it. */
    fun markInstalled(projectId: String) {
        synchronized(lock) {
            search = search.copy(hits = search.hits.map { if (it.projectId == projectId) it.copy(installed = true) else it })
            versions?.takeIf { it.project.projectId == projectId }?.let { versions = it.copy(project = it.project.copy(installed = true)) }
        }
    }

    fun beginVersions(
        requestId: String,
        project: AddonProjectPacket,
        allVersions: Boolean,
    ) {
        synchronized(lock) {
            // Switching "Show all" asks again for the same project; keep its gallery meanwhile.
            val gallery = versions?.takeIf { it.project.projectId == project.projectId }?.gallery.orEmpty()
            versions = AddonVersionsView(requestId, project, allVersions, loading = true, gallery = gallery)
        }
    }

    fun updateVersions(packet: AddonVersionsPacket) {
        synchronized(lock) {
            val current = versions ?: return
            if (packet.requestId != current.requestId) return
            versions = current.copy(versions = packet.versions, loading = false, gallery = packet.gallery)
        }
    }

    fun closeVersions() {
        synchronized(lock) {
            versions = null
        }
    }

    fun beginInstalled(requestId: String) {
        synchronized(lock) {
            installed = installed.copy(requestId = requestId, loading = true, error = null, collecting = emptyList())
        }
    }

    /** Merges one page; returns the next offset to ask for, or null when the list is complete. */
    fun updateInstalled(packet: AddonInstalledPacket): Int? {
        synchronized(lock) {
            val current = installed
            if (packet.requestId != current.requestId) return null
            val collected = if (packet.offset == 0) packet.entries else current.collecting + packet.entries
            pendingChanges = packet.pendingChanges
            val next = packet.nextOffset?.takeIf { packet.entries.isNotEmpty() }
            installed =
                if (next != null) {
                    current.copy(collecting = collected)
                } else {
                    AddonInstalledView(requestId = current.requestId, entries = collected, loaded = true, notice = packet.notice)
                }
            return next
        }
    }

    fun updateActionResult(packet: AddonActionResultPacket) {
        synchronized(lock) {
            actionResult = packet
            pendingChanges = packet.pendingChanges
        }
    }

    /** Routes an error to whichever request it answers. */
    fun updateError(packet: AddonErrorPacket) {
        synchronized(lock) {
            val id = packet.requestId
            when {
                id == infoRequestId -> infoError = packet.message
                id == search.requestId -> search = search.copy(loading = false, error = packet.message)
                id == versions?.requestId -> versions = versions?.copy(loading = false, error = packet.message)
                id == installed.requestId -> installed = installed.copy(loading = false, error = packet.message)
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            info = null
            infoError = null
            infoRequestId = null
            search = AddonSearchView()
            versions = null
            installed = AddonInstalledView()
            actionResult = null
            pendingChanges = 0
        }
    }
}

data class AddonSearchView(
    val requestId: String? = null,
    val query: String = "",
    val sort: String = "relevance",
    val allVersions: Boolean = false,
    /** modrinth or hangar. */
    val source: String = ADDON_SOURCE_MODRINTH,
    val hits: List<AddonProjectPacket> = emptyList(),
    val total: Int = 0,
    val nextOffset: Int? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

data class AddonVersionsView(
    val requestId: String,
    val project: AddonProjectPacket,
    val allVersions: Boolean,
    val versions: List<AddonVersionPacket> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val gallery: List<AddonGalleryImagePacket> = emptyList(),
)

data class AddonInstalledView(
    val requestId: String? = null,
    val entries: List<AddonInstalledEntryPacket> = emptyList(),
    /** Pages received so far for a list that is still arriving. */
    val collecting: List<AddonInstalledEntryPacket> = emptyList(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
)
