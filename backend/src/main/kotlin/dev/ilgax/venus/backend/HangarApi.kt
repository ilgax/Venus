package dev.ilgax.venus.backend

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** The parts of Hangar's v1 API (hangar.papermc.io) the Plugins page uses. All of them work without an API key. */
interface HangarApi {
    /** [platform] is Hangar's PAPER; [sort] is Hangar's, such as -downloads, or null for relevance. */
    fun search(
        query: String,
        platform: String,
        gameVersion: String?,
        sort: String?,
        offset: Int,
        limit: Int,
    ): HangarProjectPage

    fun project(slugOrId: String): HangarProject

    /** Newest first. */
    fun versions(
        slugOrId: String,
        platform: String,
        gameVersion: String?,
        limit: Int,
    ): List<HangarVersion>

    fun version(
        slugOrId: String,
        name: String,
    ): HangarVersion

    /** The project a file belongs to, by SHA-256, or null when Hangar doesn't know it. */
    fun projectByHash(sha256: String): HangarProject?

    fun download(
        url: String,
        maxBytes: Long,
    ): ByteArray
}

class HangarException(
    message: String,
) : AddonSourceException(message)

@Serializable
data class HangarPagination(
    val limit: Int = 0,
    val offset: Int = 0,
    val count: Int = 0,
)

@Serializable
data class HangarProjectPage(
    val pagination: HangarPagination = HangarPagination(),
    val result: List<HangarProject> = emptyList(),
)

@Serializable
data class HangarProject(
    val id: Long = 0,
    val name: String = "",
    val namespace: HangarNamespace,
    val stats: HangarProjectStats = HangarProjectStats(),
    val category: String = "",
    val description: String = "",
    val avatarUrl: String? = null,
)

@Serializable
data class HangarNamespace(
    val owner: String = "",
    val slug: String,
)

@Serializable
data class HangarProjectStats(
    val downloads: Long = 0,
    val stars: Long = 0,
)

@Serializable
data class HangarVersionPage(
    val pagination: HangarPagination = HangarPagination(),
    val result: List<HangarVersion> = emptyList(),
)

@Serializable
data class HangarVersion(
    val name: String,
    val createdAt: String = "",
    val channel: HangarChannel? = null,
    val stats: HangarVersionStats = HangarVersionStats(),
    /** By platform: PAPER, VELOCITY, WATERFALL. */
    val downloads: Map<String, HangarDownload> = emptyMap(),
    val pluginDependencies: Map<String, List<HangarDependency>> = emptyMap(),
    val platformDependencies: Map<String, List<String>> = emptyMap(),
)

@Serializable
data class HangarChannel(
    val name: String = "",
)

@Serializable
data class HangarVersionStats(
    val totalDownloads: Long = 0,
)

@Serializable
data class HangarDownload(
    val fileInfo: HangarFileInfo? = null,
    /** Set when the file lives elsewhere (GitHub, Spigot...), so it can't be downloaded from Hangar. */
    val externalUrl: String? = null,
    val downloadUrl: String? = null,
)

@Serializable
data class HangarFileInfo(
    val name: String,
    val sizeBytes: Long = 0,
    val sha256Hash: String? = null,
)

@Serializable
data class HangarDependency(
    val name: String = "",
    /** Set for a dependency that is itself on Hangar. */
    val projectId: Long? = null,
    val required: Boolean = false,
    val externalUrl: String? = null,
)

class HttpHangarApi(
    userAgent: String,
    private val baseUrl: String = "https://hangar.papermc.io/api/v1",
) : HangarApi {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = AddonHttp("Hangar", userAgent, ::HangarException)

    override fun search(
        query: String,
        platform: String,
        gameVersion: String?,
        sort: String?,
        offset: Int,
        limit: Int,
    ): HangarProjectPage {
        val params =
            buildList {
                if (query.isNotBlank()) add("query=${encode(query)}")
                add("platform=${encode(platform)}")
                gameVersion?.let { add("version=${encode(it)}") }
                sort?.let { add("sort=${encode(it)}") }
                add("offset=$offset")
                add("limit=$limit")
            }
        return json.decodeFromString(http.get("$baseUrl/projects?${params.joinToString("&")}"))
    }

    override fun project(slugOrId: String): HangarProject = json.decodeFromString(http.get("$baseUrl/projects/${encode(slugOrId)}"))

    override fun versions(
        slugOrId: String,
        platform: String,
        gameVersion: String?,
        limit: Int,
    ): List<HangarVersion> {
        val params =
            buildList {
                add("platform=${encode(platform)}")
                gameVersion?.let { add("platformVersion=${encode(it)}") }
                add("limit=$limit")
                add("offset=0")
            }
        val page: HangarVersionPage =
            json.decodeFromString(
                http.get("$baseUrl/projects/${encode(slugOrId)}/versions?${params.joinToString("&")}"),
            )
        return page.result
    }

    override fun version(
        slugOrId: String,
        name: String,
    ): HangarVersion = json.decodeFromString(http.get("$baseUrl/projects/${encode(slugOrId)}/versions/${encode(name)}"))

    override fun projectByHash(sha256: String): HangarProject? =
        http.getOrNull("$baseUrl/versions/hash/${encode(sha256)}")?.let { json.decodeFromString(it) }

    override fun download(
        url: String,
        maxBytes: Long,
    ): ByteArray = http.download(url, maxBytes)

    private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20")
}
