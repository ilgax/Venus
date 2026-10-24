package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.CONFIG_FORMAT_JSON
import dev.ilgax.venus.protocol.CONFIG_FORMAT_PROPERTIES
import dev.ilgax.venus.protocol.CONFIG_FORMAT_TOML
import dev.ilgax.venus.protocol.CONFIG_FORMAT_YAML
import dev.ilgax.venus.protocol.CONFIG_KIND_LIST
import dev.ilgax.venus.protocol.CONFIG_KIND_OTHER
import dev.ilgax.venus.protocol.CONFIG_KIND_SECTION
import dev.ilgax.venus.protocol.ConfigContentPacket
import dev.ilgax.venus.protocol.ConfigFile
import dev.ilgax.venus.protocol.ConfigFilesGetPacket
import dev.ilgax.venus.protocol.ConfigFilesPacket
import dev.ilgax.venus.protocol.ConfigReadPacket
import dev.ilgax.venus.protocol.ConfigResultPacket
import dev.ilgax.venus.protocol.ConfigSavePacket
import dev.ilgax.venus.protocol.ConfigValue
import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_CONFIG_COMMENT_LENGTH
import dev.ilgax.venus.protocol.MAX_CONFIG_FILE_BYTES
import dev.ilgax.venus.protocol.MAX_CONFIG_VALUE_LENGTH
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.configChangeProblem
import dev.ilgax.venus.protocol.configKeyLabel
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.extension
import kotlin.io.path.name

/**
 * The Plugins / Mods tab of Server Settings: finds plugin and mod config files, reads one into values for
 * the panel's form, and writes changed values back in place. Only files the listing offers can be read or
 * written, and Venus's own folder (which holds its keys) is never offered.
 */
class BackendConfigFilesHandler(
    private val platform: BackendPlatform,
    private val json: Json,
) {
    fun handleList(
        player: BackendPlayer,
        packet: ConfigFilesGetPacket,
    ) {
        val all = files()
        val kind = addonKind()
        var shown = all
        while (true) {
            val reply = ConfigFilesPacket("config_files", packet.requestId, shown, shown.size < all.size, kind)
            val encoded = json.encodeToString(ConfigFilesPacket.serializer(), reply)
            if (encoded.toByteArray(Charsets.UTF_8).size <= MAX_PACKET_SIZE || shown.isEmpty()) {
                platform.sendData(player, encoded)
                return
            }
            shown = shown.take((shown.size * 3) / 4)
        }
    }

    fun handleRead(
        player: BackendPlayer,
        packet: ConfigReadPacket,
    ) {
        val loaded =
            try {
                load(packet.path)
            } catch (e: ConfigRefusal) {
                content(player, ConfigContentPacket("config_content", packet.requestId, packet.path, problem = e.message))
                return
            }
        val values = loaded.nodes.map(::toValue)
        val offset = packet.offset.coerceAtMost(values.size)
        // As many values as fit in one packet, at least one.
        var count = values.size - offset
        while (true) {
            val next = if (offset + count < values.size) offset + count else null
            val reply =
                ConfigContentPacket(
                    "config_content",
                    packet.requestId,
                    packet.path,
                    loaded.modifiedAt,
                    values.subList(offset, offset + count),
                    offset,
                    values.size,
                    next,
                )
            val encoded = json.encodeToString(ConfigContentPacket.serializer(), reply)
            if (encoded.toByteArray(Charsets.UTF_8).size <= MAX_PACKET_SIZE || count <= 1) {
                platform.sendData(player, encoded)
                return
            }
            count = (count * 2) / 3
        }
    }

    fun handleSave(
        player: BackendPlayer,
        packet: ConfigSavePacket,
    ) {
        val message =
            try {
                save(packet)
            } catch (e: ConfigRefusal) {
                result(player, packet.requestId, packet.path, false, e.message.orEmpty())
                return
            } catch (e: Exception) {
                platform.logger.warning("Venus could not write ${packet.path}", e)
                result(
                    player,
                    packet.requestId,
                    packet.path,
                    false,
                    "Couldn't write ${packet.path}: ${e.message ?: e.javaClass.simpleName}",
                )
                return
            }
        platform.logger.info("${player.name} changed ${packet.path}: ${packet.changes.joinToString(", ") { it.path.joinToString(".") }}")
        result(player, packet.requestId, packet.path, true, message)
    }

    // ---- Reading and writing ----

    private class Loaded(
        val file: Path,
        val text: String,
        val charset: Charset,
        val modifiedAt: Long,
        val nodes: List<ConfigNode>,
    )

    private class ConfigRefusal(
        message: String,
    ) : Exception(message)

    private fun load(path: String): Loaded {
        val entry = files().firstOrNull { it.path == path } ?: throw ConfigRefusal("$path isn't a config file Venus offers.")
        if (entry.tooBig) throw ConfigRefusal("$path is too big for a form. Edit it in Files.")
        val file = platform.serverDirectory.resolve(path)
        val (modifiedAt, bytes) =
            try {
                Files.getLastModifiedTime(file).toMillis() to Files.readAllBytes(file)
            } catch (_: NoSuchFileException) {
                throw ConfigRefusal("$path is gone. Refresh the list.")
            }
        if (bytes.size > MAX_CONFIG_FILE_BYTES) throw ConfigRefusal("$path is too big for a form. Edit it in Files.")
        val (text, charset) = decode(bytes)
        val nodes =
            try {
                ConfigFormats.parse(entry.format, text)
            } catch (e: ConfigParseException) {
                throw ConfigRefusal("Venus couldn't read $path: ${e.message} Edit it in Files.")
            } catch (e: Exception) {
                throw ConfigRefusal("Venus couldn't read $path. Edit it in Files.")
            }
        return Loaded(file, text, charset, modifiedAt, markDuplicates(nodes))
    }

    /** A key written twice can't be told apart, so neither copy is offered for editing. */
    private fun markDuplicates(nodes: List<ConfigNode>): List<ConfigNode> {
        val counts = nodes.groupingBy { it.path }.eachCount()
        return nodes.map { node ->
            if ((counts[node.path] ?: 0) > 1 && node.kind != CONFIG_KIND_SECTION) {
                ConfigNode(node.path, CONFIG_KIND_OTHER, comment = node.comment)
            } else {
                node
            }
        }
    }

    private fun save(packet: ConfigSavePacket): String {
        if (packet.changes.isEmpty()) throw ConfigRefusal("Nothing to save.")
        val loaded = load(packet.path)
        if (loaded.modifiedAt !=
            packet.modifiedAt
        ) {
            throw ConfigRefusal("${packet.path} changed since you opened it. Refresh and try again.")
        }
        val byPath = loaded.nodes.associateBy { it.path }
        val edits =
            packet.changes.map { change ->
                val node = byPath[change.path] ?: throw ConfigRefusal("${change.path.joinToString(".")} isn't in ${packet.path}.")
                val label = configKeyLabel(change.path.last())
                if (!node.editable ||
                    node.kind == CONFIG_KIND_SECTION
                ) {
                    throw ConfigRefusal("$label can't be changed here. Edit it in Files.")
                }
                configChangeProblem(node.kind, change, label)?.let { throw ConfigRefusal(it) }
                node to change
            }
        if (edits.map { it.first.path }.distinct().size != edits.size) throw ConfigRefusal("A key was changed twice.")
        val updated = ConfigFormats.apply(loaded.text, edits)
        // The result must still read back, with the new values where they were sent.
        val entry = files().first { it.path == packet.path }
        val check =
            try {
                ConfigFormats.parse(entry.format, updated).associateBy { it.path }
            } catch (_: Exception) {
                throw ConfigRefusal("Venus couldn't write these values safely. Edit ${packet.path} in Files.")
            }
        for ((node, change) in edits) {
            val read = check[node.path]
            val same = if (node.kind == CONFIG_KIND_LIST) read?.items == change.items else read?.value?.trim() == change.value.trim()
            if (!same) throw ConfigRefusal("Venus couldn't write ${configKeyLabel(node.path.last())} safely. Edit ${packet.path} in Files.")
        }
        val temporary = loaded.file.resolveSibling("${loaded.file.fileName}.venus.tmp")
        Files.write(temporary, updated.toByteArray(loaded.charset))
        try {
            Files.move(temporary, loaded.file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, loaded.file, StandardCopyOption.REPLACE_EXISTING)
        }
        val count = edits.size
        val saved = if (count == 1) "Saved 1 change" else "Saved $count changes"
        val owner = if (addonKind() == "mod") "the mod" else "the plugin"
        return "$saved to ${loaded.file.name}. Restart the server or use $owner's reload command to apply."
    }

    private fun toValue(node: ConfigNode): ConfigValue {
        val comment = node.comment.take(MAX_CONFIG_COMMENT_LENGTH)
        val tooLong =
            node.value.length > MAX_CONFIG_VALUE_LENGTH ||
                node.items.size > MAX_LIST_ITEMS ||
                node.items.any { it.length > MAX_CONFIG_VALUE_LENGTH }
        return ConfigValue(
            node.path,
            node.kind,
            node.value.take(MAX_CONFIG_VALUE_LENGTH),
            node.items.take(MAX_LIST_ITEMS).map { it.take(MAX_CONFIG_VALUE_LENGTH) },
            comment,
            node.editable && !tooLong,
        )
    }

    private fun decode(bytes: ByteArray): Pair<String, Charset> =
        try {
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString() to Charsets.UTF_8
        } catch (_: CharacterCodingException) {
            String(bytes, Charsets.ISO_8859_1) to Charsets.ISO_8859_1
        }

    // ---- Finding the files ----

    private fun addonKind(): String {
        platform.addons()?.let { return it.kind.id }
        return if (Files.isDirectory(platform.serverDirectory.resolve("plugins"))) "plugin" else "mod"
    }

    /** The config files the tab offers: the server's own first, then by plugin or mod. */
    internal fun files(): List<ConfigFile> {
        val server = platform.serverDirectory.toAbsolutePath().normalize()
        val own = platform.dataDirectory.toAbsolutePath().normalize()
        val found = mutableListOf<ConfigFile>()

        fun add(
            file: Path,
            owner: String,
        ) {
            val format = formatOf(file) ?: return
            val absolute = file.toAbsolutePath().normalize()
            if (absolute.startsWith(own) || !absolute.startsWith(server)) return
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return
            val size = runCatching { Files.size(file) }.getOrDefault(0L)
            val path = server.relativize(absolute).joinToString("/")
            found += ConfigFile(path, owner, format, size, size > MAX_CONFIG_FILE_BYTES)
        }
        SERVER_FILES.forEach { add(server.resolve(it), SERVER_OWNER) }
        if (addonKind() == "plugin") {
            val plugins = platform.addons()?.directory ?: server.resolve("plugins")
            folders(plugins).forEach { folder ->
                configFiles(folder).forEach { add(it, folder.name) }
                folders(folder)
                    .filter { it.name.lowercase() !in SKIPPED_FOLDERS }
                    .forEach { sub -> configFiles(sub).takeIf { it.size <= MAX_FILES_IN_SUBFOLDER }?.forEach { add(it, folder.name) } }
            }
        } else {
            val config = server.resolve("config")
            configFiles(config).forEach { add(it, ownerOf(it.name)) }
            folders(config).forEach { folder ->
                configFiles(folder).forEach { add(it, folder.name) }
                folders(folder)
                    .filter { it.name.lowercase() !in SKIPPED_FOLDERS }
                    .forEach { sub -> configFiles(sub).takeIf { it.size <= MAX_FILES_IN_SUBFOLDER }?.forEach { add(it, folder.name) } }
            }
        }
        return found
            .distinctBy { it.path }
            .sortedWith(compareBy<ConfigFile>({ it.owner != SERVER_OWNER }, { it.owner.lowercase() }, { it.path.lowercase() }))
            .take(MAX_FILES)
    }

    private fun folders(directory: Path): List<Path> =
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            emptyList()
        } else {
            runCatching {
                Files.list(directory).use { stream ->
                    stream
                        .filter { Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) && !it.name.startsWith(".") }
                        .sorted()
                        .toList()
                }
            }.getOrDefault(emptyList())
        }

    private fun configFiles(directory: Path): List<Path> =
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            emptyList()
        } else {
            runCatching {
                Files.list(directory).use { stream ->
                    stream
                        .filter { formatOf(it) != null && Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) && !it.name.startsWith(".") }
                        .sorted()
                        .toList()
                }
            }.getOrDefault(emptyList())
        }

    private fun result(
        player: BackendPlayer,
        requestId: String,
        path: String,
        success: Boolean,
        message: String,
    ) {
        val packet = ConfigResultPacket("config_result", requestId, path, success, message.take(MAX_ACTION_MESSAGE_LENGTH))
        platform.sendData(player, json.encodeToString(ConfigResultPacket.serializer(), packet))
    }

    private fun content(
        player: BackendPlayer,
        packet: ConfigContentPacket,
    ) {
        platform.sendData(player, json.encodeToString(ConfigContentPacket.serializer(), packet))
    }

    internal companion object {
        const val SERVER_OWNER = "Server"
        const val MAX_FILES = 400
        const val MAX_FILES_IN_SUBFOLDER = 20
        const val MAX_LIST_ITEMS = 200

        /** Paper's and Bukkit's own config files, next to server.properties. */
        val SERVER_FILES = listOf("bukkit.yml", "spigot.yml", "config/paper-global.yml", "config/paper-world-defaults.yml", "paper.yml")

        /** Folders that hold player data or caches rather than settings. */
        val SKIPPED_FOLDERS =
            setOf(
                "userdata",
                "playerdata",
                "players",
                "data",
                "cache",
                "caches",
                "logs",
                "backups",
                "libraries",
                "storage",
                "database",
                "temp",
                "tmp",
            )

        fun formatOf(file: Path): String? =
            when (file.extension.lowercase()) {
                "yml", "yaml" -> CONFIG_FORMAT_YAML
                "json" -> CONFIG_FORMAT_JSON
                "properties" -> CONFIG_FORMAT_PROPERTIES
                "toml" -> CONFIG_FORMAT_TOML
                else -> null
            }

        /** A loose file in config/ belongs to the mod its name starts with, e.g. sodium-options.json to sodium. */
        fun ownerOf(fileName: String): String =
            fileName.substringBeforeLast('.').split('-', '_', '.').firstOrNull { it.isNotEmpty() } ?: fileName
    }
}
