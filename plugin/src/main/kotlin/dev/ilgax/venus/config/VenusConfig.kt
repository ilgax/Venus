package dev.ilgax.venus.config

import dev.ilgax.venus.backend.BackendAddonConfig
import dev.ilgax.venus.backend.BackendConfig
import dev.ilgax.venus.backend.BackendFileConfig
import dev.ilgax.venus.backend.BackendFileRoot
import dev.ilgax.venus.backend.BackendFileRootMode
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File

object VenusConfig {
    private const val DEFAULT_MAX_USERS = BackendConfig.DEFAULT_MAX_USERS
    private const val DEFAULT_AUTH_TIMEOUT = BackendConfig.DEFAULT_AUTH_TIMEOUT_SECONDS

    var maxUsers: Int = DEFAULT_MAX_USERS
        private set
    var authTimeoutSeconds: Int = DEFAULT_AUTH_TIMEOUT
        private set

    @Volatile
    var files: BackendFileConfig = BackendFileConfig()
        private set
    var addons: BackendAddonConfig = BackendAddonConfig()
        private set

    @Synchronized
    fun load(plugin: JavaPlugin) {
        plugin.saveDefaultConfig()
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
