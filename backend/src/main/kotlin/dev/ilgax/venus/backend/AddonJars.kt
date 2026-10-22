package dev.ilgax.venus.backend

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipFile

/** A plugin or mod jar on disk, with the name and version its own metadata gives. */
data class AddonJar(
    val file: Path,
    val fileName: String,
    val size: Long,
    val modifiedAt: Long,
    val sha1: String,
    /** Hangar identifies files by SHA-256. */
    val sha256: String,
    val name: String,
    val version: String,
    /** The plugin name or mod id, used to protect Venus itself. */
    val id: String,
)

object AddonJars {
    private val json = Json { ignoreUnknownKeys = true }
    private val SAFE_FILE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._+\\-]{0,${MAX_FILE_NAME - 1}}")

    /** Every regular .jar file directly inside [directory], sorted by name. */
    fun list(directory: Path): List<Path> {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        return Files.newDirectoryStream(directory, "*.jar").use { stream ->
            stream
                .filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
                .sortedBy { it.fileName.toString().lowercase() }
        }
    }

    fun read(file: Path): AddonJar {
        val digest = MessageDigest.getInstance("SHA-1")
        val digest256 = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
                digest256.update(buffer, 0, read)
            }
        }
        val (id, name, version) = metadata(file)
        val fileName = file.fileName.toString()
        return AddonJar(
            file = file,
            fileName = fileName,
            size = Files.size(file),
            modifiedAt = Files.getLastModifiedTime(file).toMillis(),
            sha1 = digest.digest().joinToString("") { "%02x".format(it) },
            sha256 = digest256.digest().joinToString("") { "%02x".format(it) },
            name = name ?: fileName.removeSuffix(".jar"),
            version = version.orEmpty(),
            id = id ?: name ?: fileName,
        )
    }

    /** True for a plain jar name with no path parts, e.g. `LuckPerms-Bukkit-5.4.jar`. */
    fun isSafeFileName(name: String): Boolean = name.endsWith(".jar") && SAFE_FILE_NAME.matches(name) && ".." !in name

    fun hex(
        algorithm: String,
        bytes: ByteArray,
    ): String = MessageDigest.getInstance(algorithm).digest(bytes).joinToString("") { "%02x".format(it) }

    private fun metadata(file: Path): Triple<String?, String?, String?> =
        runCatching {
            ZipFile(file.toFile()).use { zip ->
                zip.getEntry("fabric.mod.json")?.let { entry ->
                    val root = json.parseToJsonElement(zip.getInputStream(entry).use { it.readBytes().decodeToString() }).jsonObject
                    val id = root["id"]?.jsonPrimitive?.contentOrNull
                    return@use Triple(id, root["name"]?.jsonPrimitive?.contentOrNull ?: id, root["version"]?.jsonPrimitive?.contentOrNull)
                }
                val yml = zip.getEntry("paper-plugin.yml") ?: zip.getEntry("plugin.yml") ?: return@use Triple(null, null, null)
                val lines = zip.getInputStream(yml).use { it.readBytes().decodeToString() }.lines()
                val name = topLevelValue(lines, "name")
                Triple(name, name, topLevelValue(lines, "version"))
            }
        }.getOrDefault(Triple(null, null, null))

    /** A `key: value` line at the top level of a plugin.yml, without quotes. */
    private fun topLevelValue(
        lines: List<String>,
        key: String,
    ): String? =
        lines
            .firstOrNull { it.startsWith("$key:") }
            ?.substringAfter(':')
            ?.substringBefore(" #")
            ?.trim()
            ?.removeSurrounding("\"")
            ?.removeSurrounding("'")
            ?.takeIf { it.isNotEmpty() }

    private const val MAX_FILE_NAME = 128
}
