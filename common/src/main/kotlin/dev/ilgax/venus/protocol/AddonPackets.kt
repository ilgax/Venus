package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The Plugins / Mods page: browse Modrinth through the server, install, update and remove jars.
 * The server talks to Modrinth itself, so the client never downloads or uploads a jar.
 */

@Serializable
data class AddonInfoGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
) {
    init {
        requireRequestId(requestId)
    }
}

@Serializable
data class AddonInfoPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    /** "plugin" on Paper, "mod" on Fabric. */
    val kind: String,
    val loaders: List<String>,
    @SerialName("game_version") val gameVersion: String,
    @SerialName("can_install") val canInstall: Boolean,
    @SerialName("pending_changes") val pendingChanges: Int = 0,
)

@Serializable
data class AddonSearchPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val query: String = "",
    val sort: String = "relevance",
    val offset: Int = 0,
    /** Include projects that don't list the server's Minecraft version. */
    @SerialName("all_versions") val allVersions: Boolean = false,
) {
    init {
        requireRequestId(requestId)
        require(query.length <= MAX_ADDON_QUERY_LENGTH) { "query is too long" }
        require(sort in ADDON_SORTS) { "sort is invalid" }
        require(offset in 0..MAX_ADDON_SEARCH_OFFSET) { "offset is out of range" }
    }
}

@Serializable
data class AddonProjectPacket(
    @SerialName("project_id") val projectId: String,
    val slug: String,
    val title: String,
    val author: String = "",
    val description: String = "",
    val downloads: Long = 0,
    val follows: Long = 0,
    val categories: List<String> = emptyList(),
    val installed: Boolean = false,
    /** Modrinth's icon, a cdn.modrinth.com URL; the client fetches it itself. */
    @SerialName("icon_url") val iconUrl: String? = null,
)

@Serializable
data class AddonSearchResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val offset: Int,
    val total: Int,
    val hits: List<AddonProjectPacket>,
    @SerialName("next_offset") val nextOffset: Int? = null,
)

@Serializable
data class AddonVersionsGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("project_id") val projectId: String,
    @SerialName("all_versions") val allVersions: Boolean = false,
) {
    init {
        requireRequestId(requestId)
        requireProjectId(projectId)
    }
}

@Serializable
data class AddonVersionPacket(
    val id: String,
    val name: String,
    val number: String,
    /** release, beta or alpha. */
    val channel: String,
    /** Publish date as YYYY-MM-DD. */
    val published: String,
    val downloads: Long = 0,
    @SerialName("file_name") val fileName: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    @SerialName("required_dependencies") val requiredDependencies: Int = 0,
)

@Serializable
data class AddonVersionsPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("project_id") val projectId: String,
    val versions: List<AddonVersionPacket>,
    /** The project's gallery, featured image first; the client fetches the images itself. */
    val gallery: List<AddonGalleryImagePacket> = emptyList(),
)

@Serializable
data class AddonGalleryImagePacket(
    val url: String,
    val title: String = "",
)

@Serializable
data class AddonInstalledGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val offset: Int = 0,
    /** Re-read the jars and ask Modrinth again instead of using the server's cached list. */
    val refresh: Boolean = false,
) {
    init {
        requireRequestId(requestId)
        require(offset >= 0) { "offset must be non-negative" }
    }
}

@Serializable
data class AddonInstalledEntryPacket(
    val file: String,
    val name: String,
    val version: String = "",
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("project_title") val projectTitle: String? = null,
    @SerialName("icon_url") val iconUrl: String? = null,
    @SerialName("update_version_id") val updateVersionId: String? = null,
    @SerialName("update_version") val updateVersion: String? = null,
    /** Installed, updated or removed since the server started; a restart applies it. */
    val pending: String? = null,
    /** Venus itself, which the panel cannot remove. */
    val protected: Boolean = false,
)

@Serializable
data class AddonInstalledPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val offset: Int,
    val total: Int,
    val entries: List<AddonInstalledEntryPacket>,
    @SerialName("next_offset") val nextOffset: Int? = null,
    @SerialName("pending_changes") val pendingChanges: Int = 0,
    /** Set when Modrinth couldn't be asked about the jars, so update info is missing. */
    val notice: String? = null,
)

@Serializable
data class AddonActionPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    /** install, update or remove. */
    val action: String,
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("version_id") val versionId: String? = null,
    val file: String? = null,
) {
    init {
        requireRequestId(requestId)
        require(action in ADDON_ACTIONS) { "action is invalid" }
        projectId?.let(::requireProjectId)
        versionId?.let(::requireProjectId)
        require(file == null || file.length <= MAX_ADDON_FILE_NAME_LENGTH) { "file is too long" }
    }
}

@Serializable
data class AddonActionResultPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val action: String,
    val success: Boolean,
    val message: String,
    @SerialName("pending_changes") val pendingChanges: Int = 0,
) {
    init {
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message must be at most $MAX_ACTION_MESSAGE_LENGTH chars" }
    }
}

/** A search, version list or installed list request that could not be answered. */
@Serializable
data class AddonErrorPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val message: String,
) {
    init {
        require(message.length <= MAX_ACTION_MESSAGE_LENGTH) { "message must be at most $MAX_ACTION_MESSAGE_LENGTH chars" }
    }
}

val ADDON_SORTS: Set<String> = setOf("relevance", "downloads", "follows", "newest", "updated")
val ADDON_ACTIONS: Set<String> = setOf("install", "update", "remove")
const val MAX_ADDON_QUERY_LENGTH: Int = 100
const val MAX_ADDON_SEARCH_OFFSET: Int = 10_000
const val MAX_ADDON_FILE_NAME_LENGTH: Int = 128
const val MAX_ADDON_DESCRIPTION_LENGTH: Int = 200
const val ADDON_SEARCH_PAGE_SIZE: Int = 20

private val PROJECT_ID = Regex("[A-Za-z0-9_-]{1,64}")

private fun requireRequestId(requestId: String) {
    require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
}

private fun requireProjectId(id: String) {
    require(PROJECT_ID.matches(id)) { "project id is invalid" }
}

const val MAX_ADDON_GALLERY_IMAGES: Int = 8
private const val MAX_ADDON_IMAGE_URL_LENGTH = 300

/** Whether [url] is an https image on Modrinth's CDN, the only host the panel loads images from. */
fun isModrinthImageUrl(url: String?): Boolean =
    url != null &&
        url.length <= MAX_ADDON_IMAGE_URL_LENGTH &&
        url.startsWith("https://cdn.modrinth.com/") &&
        url.none { it.isWhitespace() || it == '\\' }
