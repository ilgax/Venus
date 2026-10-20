package dev.ilgax.venus.backend

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/** The parts of the Modrinth v2 API the Plugins / Mods page uses. */
interface ModrinthApi {
    fun search(
        query: String,
        facets: List<List<String>>,
        sort: String,
        offset: Int,
        limit: Int,
    ): ModrinthSearchResult

    fun projectVersions(
        projectId: String,
        loaders: List<String>,
        gameVersions: List<String>,
    ): List<ModrinthVersion>

    fun version(versionId: String): ModrinthVersion

    /** The version each file belongs to, keyed by SHA-1. Files Modrinth doesn't know are left out. */
    fun versionsByHash(sha1: List<String>): Map<String, ModrinthVersion>

    /** The newest version that fits [loaders] and [gameVersions] for each file's project, keyed by SHA-1. */
    fun latestByHash(
        sha1: List<String>,
        loaders: List<String>,
        gameVersions: List<String>,
    ): Map<String, ModrinthVersion>

    fun projects(ids: List<String>): List<ModrinthProject>

    /** Downloads [url], failing when it is bigger than [maxBytes]. */
    fun download(
        url: String,
        maxBytes: Long,
    ): ByteArray
}

class ModrinthException(
    message: String,
) : RuntimeException(message)

@Serializable
data class ModrinthSearchResult(
    val hits: List<ModrinthSearchHit> = emptyList(),
    val offset: Int = 0,
    val limit: Int = 0,
    @SerialName("total_hits") val totalHits: Int = 0,
)

@Serializable
data class ModrinthSearchHit(
    @SerialName("project_id") val projectId: String,
    val slug: String = "",
    val title: String = "",
    val description: String = "",
    val author: String = "",
    val downloads: Long = 0,
    val follows: Long = 0,
    val categories: List<String> = emptyList(),
    @SerialName("display_categories") val displayCategories: List<String> = emptyList(),
    @SerialName("icon_url") val iconUrl: String? = null,
)

@Serializable
data class ModrinthProject(
    val id: String,
    val slug: String = "",
    val title: String = "",
    val description: String = "",
    val downloads: Long = 0,
    val followers: Long = 0,
    val categories: List<String> = emptyList(),
    @SerialName("icon_url") val iconUrl: String? = null,
    val gallery: List<ModrinthGalleryImage> = emptyList(),
)

@Serializable
data class ModrinthGalleryImage(
    val url: String,
    val title: String? = null,
    val featured: Boolean = false,
    val ordering: Long = 0,
)

@Serializable
data class ModrinthVersion(
    val id: String,
    @SerialName("project_id") val projectId: String,
    val name: String = "",
    @SerialName("version_number") val versionNumber: String = "",
    @SerialName("version_type") val versionType: String = "release",
    @SerialName("date_published") val datePublished: String = "",
    val downloads: Long = 0,
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    val files: List<ModrinthFile> = emptyList(),
    val dependencies: List<ModrinthDependency> = emptyList(),
) {
    /** The file Modrinth marks primary, or the first one. */
    fun primaryFile(): ModrinthFile? = files.firstOrNull { it.primary } ?: files.firstOrNull()
}

@Serializable
data class ModrinthFile(
    val url: String,
    val filename: String,
    val size: Long = 0,
    val primary: Boolean = false,
    val hashes: Map<String, String> = emptyMap(),
)

@Serializable
data class ModrinthDependency(
    @SerialName("version_id") val versionId: String? = null,
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("dependency_type") val dependencyType: String = "",
)

class HttpModrinthApi(
    private val userAgent: String,
    private val baseUrl: String = "https://api.modrinth.com/v2",
    private val client: HttpClient =
        HttpClient
            .newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build(),
) : ModrinthApi {
    private val json = Json { ignoreUnknownKeys = true }

    override fun search(
        query: String,
        facets: List<List<String>>,
        sort: String,
        offset: Int,
        limit: Int,
    ): ModrinthSearchResult {
        val facetJson = buildJsonArray { facets.forEach { group -> add(buildJsonArray { group.forEach { add(it) } }) } }
        val url =
            "$baseUrl/search?query=${encode(query)}&facets=${encode(facetJson.toString())}" +
                "&index=${encode(sort)}&offset=$offset&limit=$limit"
        return json.decodeFromString(get(url))
    }

    override fun projectVersions(
        projectId: String,
        loaders: List<String>,
        gameVersions: List<String>,
    ): List<ModrinthVersion> {
        val params =
            buildList {
                if (loaders.isNotEmpty()) add("loaders=${encode(jsonList(loaders))}")
                if (gameVersions.isNotEmpty()) add("game_versions=${encode(jsonList(gameVersions))}")
            }.joinToString("&")
        val suffix = if (params.isEmpty()) "" else "?$params"
        return json.decodeFromString(get("$baseUrl/project/${encode(projectId)}/version$suffix"))
    }

    override fun version(versionId: String): ModrinthVersion = json.decodeFromString(get("$baseUrl/version/${encode(versionId)}"))

    override fun versionsByHash(sha1: List<String>): Map<String, ModrinthVersion> {
        if (sha1.isEmpty()) return emptyMap()
        val body =
            buildJsonObject {
                putJsonArray("hashes") { sha1.forEach { add(it) } }
                put("algorithm", "sha1")
            }
        return json.decodeFromString(post("$baseUrl/version_files", body.toString()))
    }

    override fun latestByHash(
        sha1: List<String>,
        loaders: List<String>,
        gameVersions: List<String>,
    ): Map<String, ModrinthVersion> {
        if (sha1.isEmpty()) return emptyMap()
        val body =
            buildJsonObject {
                putJsonArray("hashes") { sha1.forEach { add(it) } }
                put("algorithm", "sha1")
                putJsonArray("loaders") { loaders.forEach { add(it) } }
                putJsonArray("game_versions") { gameVersions.forEach { add(it) } }
            }
        return json.decodeFromString(post("$baseUrl/version_files/update", body.toString()))
    }

    override fun projects(ids: List<String>): List<ModrinthProject> {
        if (ids.isEmpty()) return emptyList()
        return json.decodeFromString(get("$baseUrl/projects?ids=${encode(jsonList(ids))}"))
    }

    override fun download(
        url: String,
        maxBytes: Long,
    ): ByteArray {
        val request = request(url).timeout(Duration.ofSeconds(120)).GET().build()
        val response =
            try {
                client.send(request, HttpResponse.BodyHandlers.ofInputStream())
            } catch (e: java.io.IOException) {
                throw ModrinthException("Could not reach Modrinth: ${e.message ?: e.javaClass.simpleName}")
            }
        response.body().use { input ->
            if (response.statusCode() != 200) throw ModrinthException("Modrinth download failed (HTTP ${response.statusCode()}).")
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                if (output.size() > maxBytes) {
                    throw ModrinthException("The file is bigger than Venus allows (${maxBytes / (1024 * 1024)} MB).")
                }
            }
            return output.toByteArray()
        }
    }

    private fun get(url: String): String = send(request(url).GET().build())

    private fun post(
        url: String,
        body: String,
    ): String =
        send(
            request(url)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
        )

    private fun request(url: String): HttpRequest.Builder =
        HttpRequest
            .newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")

    private fun send(request: HttpRequest): String {
        val response =
            try {
                client.send(request, HttpResponse.BodyHandlers.ofString())
            } catch (e: java.io.IOException) {
                throw ModrinthException("Could not reach Modrinth: ${e.message ?: e.javaClass.simpleName}")
            }
        return when (response.statusCode()) {
            200 -> response.body()
            404 -> throw ModrinthException("Modrinth doesn't have that project or version.")
            429 -> throw ModrinthException("Modrinth is rate limiting this server; try again in a minute.")
            else -> throw ModrinthException("Modrinth answered HTTP ${response.statusCode()}.")
        }
    }

    private fun jsonList(values: List<String>): String = buildJsonArray { values.forEach { add(it) } }.toString()

    private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)
}
