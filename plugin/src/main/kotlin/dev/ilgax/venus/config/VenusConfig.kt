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
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File

object VenusConfig {
    private const val DEFAULT_MAX_USERS = BackendConfig.DEFAULT_MAX_USERS
    private const val DEFAULT_AUTH_TIMEOUT = BackendConfig.DEFAULT_AUTH_TIMEOUT_SECONDS
    private const val MAX_PORT = 65_535

    var maxUsers: Int = DEFAULT_MAX_USERS
        private set
    var authTimeoutSeconds: Int = DEFAULT_AUTH_TIMEOUT
        private set

    @Volatile
    var files: BackendFileConfig = BackendFileConfig()
        private set
    var addons: BackendAddonConfig = BackendAddonConfig()
        private set

    @Volatile
    var events: BackendEventConfig = BackendEventConfig()
        private set

    @Volatile
    var backups: BackendBackupConfig = BackendBackupConfig()
        private set

    @Synchronized
    fun load(plugin: JavaPlugin) {
        plugin.saveDefaultConfig()
        refreshMaxUsersComment(plugin)
        plugin.reloadConfig()
        val config = plugin.config

        maxUsers =
            boundedOrDefault(
                value = config.getInt("max_users", DEFAULT_MAX_USERS),
                defaultValue = DEFAULT_MAX_USERS,
                maxValue = BackendConfig.MAX_USERS_LIMIT,
                key = "max_users",
                plugin = plugin,
            )
        authTimeoutSeconds =
            boundedOrDefault(
                value = config.getInt("auth_timeout_seconds", DEFAULT_AUTH_TIMEOUT),
                defaultValue = DEFAULT_AUTH_TIMEOUT,
                maxValue = BackendConfig.MAX_AUTH_TIMEOUT_LIMIT,
                key = "auth_timeout_seconds",
                plugin = plugin,
            )
        files = loadFiles(config, plugin)
        addons = BackendAddonConfig(install = config.getBoolean("addons.install", true))
        events = loadEvents(config, plugin)
        backups =
            BackendBackupConfig(
                config.getString("backups.directory")?.trim()?.takeIf { it.isNotEmpty() } ?: BackendBackupConfig.DEFAULT_DIRECTORY,
            )

        plugin.logger.info(
            "Config loaded — max_users: $maxUsers, auth_timeout: ${authTimeoutSeconds}s",
        )
    }

    private fun loadFiles(
        config: org.bukkit.configuration.file.FileConfiguration,
        plugin: JavaPlugin,
    ): BackendFileConfig {
        val section = config.getConfigurationSection("files")
        val rootsSection = section?.getConfigurationSection("roots")
        val roots =
            rootsSection
                ?.getKeys(false)
                ?.mapNotNull { id ->
                    val root = rootsSection.getConfigurationSection(id) ?: return@mapNotNull null
                    val path = root.getString("path")?.trim().orEmpty()
                    val label = root.getString("label", id)?.trim().orEmpty()
                    val mode =
                        when (root.getString("mode", "read_only")?.lowercase()) {
                            "read_write" -> BackendFileRootMode.READ_WRITE
                            "read_only" -> BackendFileRootMode.READ_ONLY
                            else -> {
                                plugin.logger.warning("Invalid Venus file root mode for $id; skipping root.")
                                return@mapNotNull null
                            }
                        }
                    try {
                        BackendFileRoot(id, label, path, mode)
                    } catch (e: IllegalArgumentException) {
                        plugin.logger.warning("Invalid Venus file root $id: ${e.message}; skipping root.")
                        null
                    }
                }.orEmpty()
        return BackendFileConfig(
            roots = roots,
            reservedFreeBytes =
                section
                    ?.getLong("reserved_free_bytes", BackendFileConfig.DEFAULT_RESERVED_FREE_BYTES)
                    ?.coerceAtLeast(0) ?: BackendFileConfig.DEFAULT_RESERVED_FREE_BYTES,
            maxConcurrentTransfers =
                section
                    ?.getInt("max_concurrent_transfers", BackendFileConfig.DEFAULT_MAX_CONCURRENT_TRANSFERS)
                    ?.coerceIn(1, 8) ?: BackendFileConfig.DEFAULT_MAX_CONCURRENT_TRANSFERS,
            idleTimeoutSeconds =
                section
                    ?.getInt("idle_timeout_seconds", BackendFileConfig.DEFAULT_IDLE_TIMEOUT_SECONDS)
                    ?.coerceIn(5, 600) ?: BackendFileConfig.DEFAULT_IDLE_TIMEOUT_SECONDS,
            clientSetup = section?.getBoolean("client_setup", true) ?: true,
        )
    }

    /** `events`: webhooks, limits and the web request server. */
    private fun loadEvents(
        config: org.bukkit.configuration.file.FileConfiguration,
        plugin: JavaPlugin,
    ): BackendEventConfig =
        BackendEventConfig(
            webhooks = loadWebhooks(config, plugin),
            limits = loadEventLimits(config, plugin),
            web = loadEventWeb(config, plugin),
        )

    /** `events.webhooks`: a name per webhook URL. Invalid entries are skipped with a warning. */
    private fun loadWebhooks(
        config: org.bukkit.configuration.file.FileConfiguration,
        plugin: JavaPlugin,
    ): Map<String, String> {
        val section = config.getConfigurationSection("events.webhooks") ?: return emptyMap()
        return section
            .getKeys(false)
            .mapNotNull { name ->
                val url = section.getString(name)?.trim().orEmpty()
                when {
                    !isEventWebhookName(name) -> {
                        plugin.logger.warning("Invalid Venus webhook name $name (letters, digits, - and _ only); skipping it.")
                        null
                    }
                    !BackendEventConfig.isWebhookUrl(url) -> {
                        plugin.logger.warning("Venus webhook $name needs an http(s) URL; skipping it.")
                        null
                    }
                    else -> name to url
                }
            }.toMap()
    }

    private fun loadEventLimits(
        config: org.bukkit.configuration.file.FileConfiguration,
        plugin: JavaPlugin,
    ): EventLimits {
        val section = config.getConfigurationSection("events.limits")

        fun limit(
            key: String,
            defaultValue: Int,
            maxValue: Int,
        ): Int {
            val value = section?.get(key) ?: return defaultValue
            val number = value.toString().toLongOrNull()?.takeIf { it >= 1 }
            if (number != null && number <= maxValue) return number.toInt()
            val used = if (number == null) defaultValue else maxValue
            plugin.logger.warning("Invalid Venus config events.limits.$key=$value; using $used.")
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

    /** `events.web`. The token is a secret, so no warning ever repeats a value of this section. */
    private fun loadEventWeb(
        config: org.bukkit.configuration.file.FileConfiguration,
        plugin: JavaPlugin,
    ): BackendEventWebConfig {
        val section = config.getConfigurationSection("events.web") ?: return BackendEventWebConfig()
        val port =
            section.get("port")?.let { value ->
                value.toString().toIntOrNull()?.takeIf { it in 0..MAX_PORT }
                    ?: 0.also { plugin.logger.warning("Invalid Venus config events.web.port; leaving web requests off.") }
            } ?: 0
        return BackendEventWebConfig(
            port = port,
            address = section.getString("address")?.trim()?.takeIf { it.isNotEmpty() } ?: BackendEventWebConfig.DEFAULT_ADDRESS,
            token =
                section
                    .get("token")
                    ?.toString()
                    ?.trim()
                    .orEmpty(),
        )
    }

    /**
     * Rewrites the comment above `max_users` in a config.yml written by an older Venus, which said it capped
     * sessions at once while it caps stored keys. Only that comment line changes, as text, so values, other
     * comments and layout stay as they are; a file that can't be read or written is left alone.
     */
    private fun refreshMaxUsersComment(plugin: JavaPlugin) {
        runCatching {
            val file = File(plugin.dataFolder, "config.yml")
            if (!file.isFile) return
            val updated = BackendConfig.withCurrentMaxUsersComment(file.readText()) ?: return
            file.writeText(updated)
            plugin.logger.info("Updated the max_users comment in config.yml: it counts stored keys, not sessions at once.")
        }.onFailure { plugin.logger.warning("Couldn't update the max_users comment in config.yml: ${it.message}") }
    }

    /**
     * Re-reads config.yml, replaces its `files.roots` with [update] applied to the roots on disk, saves it and
     * makes the file settings live. Re-reading first keeps hand edits made since the last load.
     */
    @Synchronized
    fun saveRoots(
        plugin: JavaPlugin,
        update: (List<BackendFileRoot>) -> List<BackendFileRoot>,
    ): List<BackendFileRoot> {
        // Loaded directly rather than with reloadConfig(): that swallows YAML errors and returns an empty
        // config, and saving it would wipe the file. Here a broken file fails the save instead.
        val file = File(plugin.dataFolder, "config.yml")
        if (!file.exists()) plugin.saveDefaultConfig()
        val config = YamlConfiguration().apply { load(file) }
        val onDisk = loadFiles(config, plugin)
        val roots = update(onDisk.roots)
        config.set("files.roots", null)
        val section = config.createSection("files.roots")
        roots.forEach { root ->
            section.set("${root.id}.label", root.label)
            section.set("${root.id}.path", root.path)
            section.set("${root.id}.mode", root.mode.name.lowercase())
        }
        config.save(file)
        files = onDisk.copy(roots = roots)
        return roots
    }

    private fun boundedOrDefault(
        value: Int,
        defaultValue: Int,
        maxValue: Int,
        key: String,
        plugin: JavaPlugin,
    ): Int {
        if (value in 1..maxValue) return value
        plugin.logger.warning("Invalid Venus config $key=$value; using default $defaultValue.")
        return defaultValue
    }
}
