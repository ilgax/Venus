package dev.ilgax.venus.config

import dev.ilgax.venus.backend.BackendAddonConfig
import dev.ilgax.venus.backend.BackendBackupConfig
import dev.ilgax.venus.backend.BackendConfig
import dev.ilgax.venus.backend.BackendEventConfig
import dev.ilgax.venus.backend.BackendEventWebConfig
import dev.ilgax.venus.backend.BackendFileConfig
import dev.ilgax.venus.backend.BackendFileRoot
import dev.ilgax.venus.backend.BackendFileRootMode
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.isEventWebhookName
import org.slf4j.Logger
import java.io.File

class FabricVenusConfig(
    private val dataFolder: File,
    private val logger: Logger,
) {
    @Volatile
    private var current = BackendConfig()

    val backendConfig: BackendConfig
        get() = current

    @Synchronized
    fun load(): BackendConfig {
        val configFile = File(dataFolder, CONFIG_FILE_NAME)
        if (!configFile.exists()) {
            dataFolder.mkdirs()
            configFile.writeText(defaultConfigContents())
        }

        val lines = configFile.readLines()
        val values = parse(lines)
        current =
            BackendConfig(
                maxUsers =
                    boundedOrDefault(
                        value = values["max_users"],
                        defaultValue = BackendConfig.DEFAULT_MAX_USERS,
                        maxValue = BackendConfig.MAX_USERS_LIMIT,
                        key = "max_users",
                    ),
                authTimeoutSeconds =
                    boundedOrDefault(
                        value = values["auth_timeout_seconds"],
                        defaultValue = BackendConfig.DEFAULT_AUTH_TIMEOUT_SECONDS,
                        maxValue = BackendConfig.MAX_AUTH_TIMEOUT_LIMIT,
                        key = "auth_timeout_seconds",
                    ),
                files = parseFileConfig(lines),
                addons = parseAddonConfig(lines),
                events = parseEventConfig(lines),
                backups = parseBackupConfig(lines),
            )
        logger.info(
            "Fabric config loaded - max_users: ${current.maxUsers}, auth_timeout: ${current.authTimeoutSeconds}s",
        )
        return current
    }

    private fun parseFileConfig(lines: List<String>): BackendFileConfig {
        var reserved = BackendFileConfig.DEFAULT_RESERVED_FREE_BYTES
        var concurrent = BackendFileConfig.DEFAULT_MAX_CONCURRENT_TRANSFERS
        var timeout = BackendFileConfig.DEFAULT_IDLE_TIMEOUT_SECONDS
        var clientSetup = true
        val rootValues = linkedMapOf<String, MutableMap<String, String>>()
        var inFiles = false
        var inRoots = false
        var currentRoot: String? = null
        lines.forEach { raw ->
            val line = stripComment(raw).trimEnd()
            if (line.isBlank()) return@forEach
            val indent = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            val trimmed = line.trim()
            when {
                indent == 0 -> {
                    inFiles = trimmed == "files:"
                    inRoots = false
                    currentRoot = null
                }
                inFiles && indent == 2 && trimmed == "roots:" -> {
                    inRoots = true
                    currentRoot = null
                }
                inFiles && indent == 2 -> {
                    inRoots = false
                    val key = trimmed.substringBefore(':')
                    val value = trimmed.substringAfter(':').trim()
                    when (key) {
                        "reserved_free_bytes" -> reserved = value.toLongOrNull()?.coerceAtLeast(0) ?: reserved
                        "max_concurrent_transfers" -> concurrent = value.toIntOrNull()?.coerceIn(1, 8) ?: concurrent
                        "idle_timeout_seconds" -> timeout = value.toIntOrNull()?.coerceIn(5, 600) ?: timeout
                        "client_setup" -> clientSetup = value.lowercase().toBooleanStrictOrNull() ?: clientSetup
                    }
                }
                inFiles && inRoots && indent == 4 && trimmed.endsWith(':') -> {
                    val rootId = trimmed.removeSuffix(":")
                    currentRoot = rootId
                    rootValues.getOrPut(rootId) { linkedMapOf() }
                }
                inFiles && inRoots && indent >= 6 && currentRoot != null -> {
                    rootValues[currentRoot]!![trimmed.substringBefore(':')] = unquote(trimmed.substringAfter(':').trim())
                }
            }
        }
        val roots =
            rootValues.mapNotNull { (id, values) ->
                val mode =
                    when (values["mode"]?.lowercase()) {
                        "read_write" -> BackendFileRootMode.READ_WRITE
                        "read_only", null -> BackendFileRootMode.READ_ONLY
                        else -> {
                            logger.warn("Invalid Venus file root mode for {}; skipping root.", id)
                            return@mapNotNull null
                        }
                    }
                try {
                    BackendFileRoot(id, values["label"] ?: id, values["path"].orEmpty(), mode)
                } catch (e: IllegalArgumentException) {
                    logger.warn("Invalid Venus file root {}: {}; skipping root.", id, e.message)
                    null
                }
            }
        return BackendFileConfig(roots, reserved, concurrent, timeout, clientSetup)
    }

    /** The `addons:` block: `install: true|false`. */
    private fun parseAddonConfig(lines: List<String>): BackendAddonConfig {
        var inAddons = false
        var install = true
        lines.forEach { raw ->
            val line = raw.substringBefore('#').trimEnd()
            if (line.isBlank()) return@forEach
            val indent = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            val trimmed = line.trim()
            when {
                indent == 0 -> inAddons = trimmed == "addons:"
                inAddons && indent == 2 && trimmed.substringBefore(':') == "install" ->
                    install = trimmed.substringAfter(':').trim().toBooleanStrictOrNull() ?: install
            }
        }
        return BackendAddonConfig(install)
    }

    /** The `backups:` block's `directory:`. */
    private fun parseBackupConfig(lines: List<String>): BackendBackupConfig {
        var inBackups = false
        var directory = BackendBackupConfig.DEFAULT_DIRECTORY
        lines.forEach { raw ->
            val line = stripComment(raw).trimEnd()
            if (line.isBlank()) return@forEach
            val indent = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            val trimmed = line.trim()
            when {
                indent == 0 -> inBackups = trimmed == "backups:"
                inBackups && indent == 2 && trimmed.substringBefore(':') == "directory" ->
                    directory = unquote(trimmed.substringAfter(':').trim()).ifBlank { BackendBackupConfig.DEFAULT_DIRECTORY }
            }
        }
        return BackendBackupConfig(directory)
    }

    /**
     * The `events:` block: `webhooks:` (a name per URL), `limits:` and `web:`. Invalid entries are skipped or
     * replaced with a warning.
     */
    private fun parseEventConfig(lines: List<String>): BackendEventConfig {
        var inEvents = false
        var block = ""
        val webhooks = linkedMapOf<String, String>()
        val limits = mutableMapOf<String, String>()
        val web = mutableMapOf<String, String>()
        lines.forEach { raw ->
            val line = stripComment(raw).trimEnd()
            if (line.isBlank()) return@forEach
            val indent = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            val trimmed = line.trim()
            val key = trimmed.substringBefore(':').trim()
            val value = unquote(trimmed.substringAfter(':').trim())
            when {
                indent == 0 -> {
                    inEvents = trimmed == "events:"
                    block = ""
                }
                inEvents && indent == 2 -> block = key
                inEvents && indent == 4 && ':' in trimmed ->
                    when (block) {
                        "webhooks" -> addWebhook(webhooks, key, value)
                        "limits" -> limits[key] = value
                        "web" -> web[key] = value
                    }
            }
        }
        return BackendEventConfig(webhooks, parseEventLimits(limits), parseEventWeb(web))
    }

    private fun addWebhook(
        webhooks: MutableMap<String, String>,
        name: String,
        url: String,
    ) {
        when {
            !isEventWebhookName(name) -> logger.warn("Invalid Venus webhook name {} (letters, digits, - and _ only); skipping it.", name)
            !BackendEventConfig.isWebhookUrl(url) -> logger.warn("Venus webhook {} needs an http(s) URL; skipping it.", name)
            else -> webhooks[name] = url
        }
    }

    private fun parseEventLimits(values: Map<String, String>): EventLimits {
        fun limit(
            key: String,
            defaultValue: Int,
            maxValue: Int,
        ): Int {
            val text = values[key] ?: return defaultValue
            val number = text.toLongOrNull()?.takeIf { it >= 1 }
            if (number != null && number <= maxValue) return number.toInt()
            val used = if (number == null) defaultValue else maxValue
            logger.warn("Invalid Venus config events.limits.{}={}; using {}.", key, text, used)
            return used
        }
        val defaults = EventLimits()
        val max = EventLimits.HARD
        return EventLimits(
            blocks = limit("blocks", defaults.blocks, max.blocks),
            depth = limit("depth", defaults.depth, max.depth),
            tests = limit("tests", defaults.tests, max.tests),
            repeat = limit("repeat", defaults.repeat, max.repeat),
            steps = limit("steps", defaults.steps, max.steps),
            rules = limit("rules", defaults.rules, max.rules),
        )
    }

    /** `events.web`. The token is a secret, so no warning ever repeats a value of this block. */
    private fun parseEventWeb(values: Map<String, String>): BackendEventWebConfig {
        val port =
            values["port"]?.let { text ->
                text.toIntOrNull()?.takeIf { it in 0..MAX_PORT }
                    ?: 0.also { logger.warn("Invalid Venus config events.web.port; leaving web requests off.") }
            } ?: 0
        return BackendEventWebConfig(
            port = port,
            address = values["address"]?.takeIf { it.isNotBlank() } ?: BackendEventWebConfig.DEFAULT_ADDRESS,
            token = values["token"].orEmpty(),
        )
    }

    /**
     * Re-reads config.yml, replaces its `files.roots` block with [update] applied to the roots on disk, keeping
     * the rest of the file, and makes the file settings live. Re-reading first keeps hand edits since the last load.
     */
    @Synchronized
    fun saveRoots(update: (List<BackendFileRoot>) -> List<BackendFileRoot>): List<BackendFileRoot> {
        val configFile = File(dataFolder, CONFIG_FILE_NAME)
        val lines = if (configFile.exists()) configFile.readLines() else defaultConfigContents().lines()
        val onDisk = parseFileConfig(lines)
        val roots = update(onDisk.roots)
        dataFolder.mkdirs()
        configFile.writeText(replaceRoots(lines, roots).joinToString("\n", postfix = "\n"))
        current = current.copy(files = onDisk.copy(roots = roots))
        return roots
    }

    private fun unquote(value: String): String =
        when {
            value.length >= 2 && value.startsWith('\'') && value.endsWith('\'') -> value.substring(1, value.length - 1).replace("''", "'")
            value.length >= 2 && value.startsWith('"') && value.endsWith('"') -> value.substring(1, value.length - 1)
            else -> value
        }

    private fun parse(lines: List<String>): Map<String, String> =
        lines
            .asSequence()
            .map { stripComment(it).trim() }
            .filter { it.isNotEmpty() && ':' in it }
            .associate { line ->
                val key = line.substringBefore(':').trim()
                val value = line.substringAfter(':').trim()
                key to value
            }

    private fun boundedOrDefault(
        value: String?,
        defaultValue: Int,
        maxValue: Int,
        key: String,
    ): Int {
        if (value == null) return defaultValue
        value.toIntOrNull()?.takeIf { it in 1..maxValue }?.let { return it }
        logger.warn("Invalid Fabric Venus config {}={}; using default {}.", key, value, defaultValue)
        return defaultValue
    }

    private fun defaultConfigContents(): String =
        """
        ${BackendConfig.MAX_USERS_COMMENT.replace("\n", "\n        ")}
        max_users: ${BackendConfig.DEFAULT_MAX_USERS}
        auth_timeout_seconds: ${BackendConfig.DEFAULT_AUTH_TIMEOUT_SECONDS}
        files:
          reserved_free_bytes: ${BackendFileConfig.DEFAULT_RESERVED_FREE_BYTES}
          max_concurrent_transfers: ${BackendFileConfig.DEFAULT_MAX_CONCURRENT_TRANSFERS}
          idle_timeout_seconds: ${BackendFileConfig.DEFAULT_IDLE_TIMEOUT_SECONDS}
          client_setup: true
          roots: {}
        # The Mods page: approved clients can search Modrinth and install, update or remove mods.
        # Changes take effect after a restart. Set install to false to allow browsing only.
        addons:
          install: true
        # The Events page: rules that run commands, broadcasts and webhooks on a schedule or when
        # something happens. Rules live in events.json next to this file. Webhooks are named here, so
        # their URLs never reach the panel. A Discord webhook URL gets a Discord message; any other URL
        # gets a JSON POST with rule, reason, message and time.
        events:
          webhooks: {}
          # Example:
          # webhooks:
          #   staff: https://discord.com/api/webhooks/123/abc
          # How big rules may get. Larger values are capped: blocks 256, depth 10, tests 8,
          # repeat 10000, steps 100000, rules 256.
          limits:
            blocks: ${EventLimits().blocks}
            depth: ${EventLimits().depth}
            tests: ${EventLimits().tests}
            repeat: ${EventLimits().repeat}
            steps: ${EventLimits().steps}
            rules: ${EventLimits().rules}
          # Web request triggers, off while port is 0. Call a rule's hook with:
          #   curl -X POST -H "Authorization: Bearer <token>" http://127.0.0.1:8765/hook/<name>
          # address 127.0.0.1 only takes requests from this machine. token needs 16 characters or
          # more; keep it secret. This is plain http: open it only to a network you trust, or put
          # it behind an https proxy.
          web:
            port: 0
            address: 127.0.0.1
            token: ""
        # The Backups page: zips of the worlds and configs picked in the panel. directory is where they go,
        # relative to the server folder (or absolute); Files shows it read-only as Backups. What goes in and
        # how many are kept are set in the panel and stored in backups.json next to this file.
        backups:
          directory: backups
        """.trimIndent() + "\n"

    companion object {
        private const val CONFIG_FILE_NAME = "config.yml"
        private const val MAX_PORT = 65_535

        /** [lines] with the `files.roots` block swapped for [roots]; a missing block is added. */
        internal fun replaceRoots(
            lines: List<String>,
            roots: List<BackendFileRoot>,
        ): List<String> {
            fun indentOf(line: String) = line.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) Int.MAX_VALUE else it }

            fun content(line: String) = stripComment(line).trim()
            val block =
                if (roots.isEmpty()) {
                    listOf("  roots: {}")
                } else {
                    listOf("  roots:") +
                        roots.flatMap { root ->
                            listOf(
                                "    ${root.id}:",
                                "      label: ${quote(root.label)}",
                                "      path: ${quote(root.path)}",
                                "      mode: ${root.mode.name.lowercase()}",
                            )
                        }
                }
            val filesIndex = lines.indexOfFirst { indentOf(it) == 0 && content(it) == "files:" }
            if (filesIndex < 0) return lines + "files:" + block
            var filesEnd = filesIndex + 1
            while (filesEnd < lines.size && (content(lines[filesEnd]).isEmpty() || indentOf(lines[filesEnd]) > 0)) filesEnd++

            // Keep trailing blank lines and comments with the next section.
            fun blankOrTopComment(line: String) = content(line).isEmpty() && indentOf(line) !in 1 until Int.MAX_VALUE
            while (filesEnd > filesIndex + 1 && blankOrTopComment(lines[filesEnd - 1])) filesEnd--
            val rootsIndex =
                (filesIndex + 1 until filesEnd).firstOrNull {
                    indentOf(lines[it]) == 2 && content(lines[it]).substringBefore(':') == "roots"
                }
            if (rootsIndex == null) return lines.subList(0, filesEnd) + block + lines.subList(filesEnd, lines.size)
            var rootsEnd = rootsIndex + 1
            while (rootsEnd < filesEnd && indentOf(lines[rootsEnd]) >= 4) rootsEnd++
            while (rootsEnd > rootsIndex + 1 && indentOf(lines[rootsEnd - 1]) == Int.MAX_VALUE) rootsEnd--
            return lines.subList(0, rootsIndex) + block + lines.subList(rootsEnd, lines.size)
        }

        private fun quote(value: String): String = "'" + value.replace("'", "''") + "'"

        /**
         * [line] without its YAML comment: a `#` at the start or after whitespace, outside quotes. A `#` inside a
         * value such as `path: 'a#b'` or `label: Room#2` is kept.
         */
        internal fun stripComment(line: String): String {
            var quote: Char? = null
            var index = 0
            while (index < line.length) {
                val char = line[index]
                when {
                    quote == '\'' && char == '\'' && line.getOrNull(index + 1) == '\'' -> index++
                    quote == '"' && char == '\\' -> index++
                    quote != null && char == quote -> quote = null
                    quote == null && (char == '\'' || char == '"') && (index == 0 || line[index - 1].isWhitespace()) -> quote = char
                    quote == null && char == '#' && (index == 0 || line[index - 1].isWhitespace()) -> return line.substring(0, index)
                }
                index++
            }
            return line
        }
    }
}
