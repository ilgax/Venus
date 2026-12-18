package dev.ilgax.venus.client.ui.profile

object FactoryUiProfile {
    val profile: UiProfile by lazy(::create)

    /** The Plugins page, titled Mods while connected to a Fabric server. */
    const val ADDONS_PAGE_ID = "addons"

    const val EVENTS_PAGE_ID = "events"

    const val PROFILER_PAGE_ID = "profiler"

    const val BACKUPS_PAGE_ID = "backups"

    const val ACTIVITY_PAGE_ID = "activity"

    const val SERVER_SETTINGS_PAGE_ID = "server_settings"

    private fun create(): UiProfile {
        val pages =
            listOf(
                page("dashboard", "Dashboard", "dashboard", 0),
                page("players", "Players", "players", 1),
                page("files", "Files", "files", 2),
                page(ADDONS_PAGE_ID, "Plugins", "plugins", 3),
                page("console", "Console", "console", 4),
                page(EVENTS_PAGE_ID, "Events", "events", 5),
                page(BACKUPS_PAGE_ID, "Backups", "backups", 6),
                page(ACTIVITY_PAGE_ID, "Activity", "activity", 7),
                page(PROFILER_PAGE_ID, "Profiler", "profiler", 8),
                page("access", "Access", "access", 9),
                page(SERVER_SETTINGS_PAGE_ID, "Server Settings", "server", 10),
                page("settings", "Venus", "gear", 11),
            )
        val modules =
            listOf(
                module("status", UiModuleType.SERVER_STATUS, "Server"),
                metric("tps", "TPS", "tps"),
                metric("mspt", "Tick time", "mspt"),
                metric("memory", "Memory", "ram_used", "ram_max"),
                metric("players_metric", "Players", "online_players", "max_players"),
                metric("uptime", "Uptime", "uptime"),
                module("online", UiModuleType.ONLINE_PLAYERS, "Online Players"),
                module("transfers", UiModuleType.ACTIVE_TRANSFERS, "Active Transfers"),
                module("console_feed", UiModuleType.CONSOLE_FEED, "Live Console"),
                module("players_workflow", UiModuleType.PLAYERS_WORKFLOW, "Players"),
                module("files_workflow", UiModuleType.FILES_WORKFLOW, "Files"),
                module("console_log", UiModuleType.CONSOLE_LOG, "Console"),
                module("console_input", UiModuleType.CONSOLE_INPUT, "Command"),
                module("auth_workflow", UiModuleType.AUTH_WORKFLOW, "Access"),
                module("settings_profile", UiModuleType.SETTINGS_PROFILE, "UI Profile"),
                module("settings_effects", UiModuleType.SETTINGS_EFFECTS, "Effects"),
                module("addons_workflow", UiModuleType.ADDONS_WORKFLOW, "Plugins"),
                module("events_workflow", UiModuleType.EVENTS_WORKFLOW, "Events"),
                module("profiler_workflow", UiModuleType.PROFILER_WORKFLOW, "Profiler"),
                module("backups_workflow", UiModuleType.BACKUPS_WORKFLOW, "Backups"),
                module("activity_workflow", UiModuleType.ACTIVITY_WORKFLOW, "Activity"),
                module("server_settings_workflow", UiModuleType.SERVER_SETTINGS_WORKFLOW, "Server Settings"),
            )
        return UiProfile(
            id = UiProfilesFile.FACTORY_PROFILE_ID,
            name = "Factory Default",
            pages = pages,
            modules = modules,
            normalLayout = UiLayout(normalPlacements()),
            compactLayout = UiLayout(compactPlacements()),
        )
    }

    private fun normalPlacements(): List<UiPlacement> =
        listOf(
            place("status", "dashboard", 0, 0, 12, 1),
            place("tps", "dashboard", 0, 1, 2, 2),
            place("mspt", "dashboard", 2, 1, 2, 2),
            place("memory", "dashboard", 4, 1, 3, 2),
            place("players_metric", "dashboard", 7, 1, 3, 2),
            place("uptime", "dashboard", 10, 1, 2, 2),
            place("console_feed", "dashboard", 0, 3, 8, 9),
            place("online", "dashboard", 8, 3, 4, 9),
            place("transfers", "dashboard", 0, 12, 12, 2),
            place("players_workflow", "players", 0, 0, 12, 12),
            place("files_workflow", "files", 0, 0, 12, 12),
            place("addons_workflow", ADDONS_PAGE_ID, 0, 0, 12, 12),
            place("console_log", "console", 0, 0, 12, 10),
            place("console_input", "console", 0, 10, 12, 2),
            place("events_workflow", EVENTS_PAGE_ID, 0, 0, 12, 12),
            place("profiler_workflow", PROFILER_PAGE_ID, 0, 0, 12, 12),
            place("backups_workflow", BACKUPS_PAGE_ID, 0, 0, 12, 12),
            place("activity_workflow", ACTIVITY_PAGE_ID, 0, 0, 12, 12),
            place("server_settings_workflow", SERVER_SETTINGS_PAGE_ID, 0, 0, 12, 12),
            place("auth_workflow", "access", 0, 0, 12, 12),
            place("settings_profile", "settings", 0, 0, 6, 8),
            place("settings_effects", "settings", 6, 0, 6, 8),
        )

    private fun compactPlacements(): List<UiPlacement> =
        listOf(
            place("status", "dashboard", 0, 0, 6, 1),
            place("tps", "dashboard", 0, 1, 3, 2),
            place("mspt", "dashboard", 3, 1, 3, 2),
            place("memory", "dashboard", 0, 3, 3, 2),
            place("players_metric", "dashboard", 3, 3, 3, 2),
            place("uptime", "dashboard", 0, 5, 6, 2),
            place("online", "dashboard", 0, 7, 6, 5),
            place("console_feed", "dashboard", 0, 12, 6, 4),
            place("transfers", "dashboard", 0, 16, 6, 3),
            place("players_workflow", "players", 0, 0, 6, 16),
            place("files_workflow", "files", 0, 0, 6, 16),
            place("addons_workflow", ADDONS_PAGE_ID, 0, 0, 6, 16),
            place("console_log", "console", 0, 0, 6, 14),
            place("console_input", "console", 0, 14, 6, 2),
            place("events_workflow", EVENTS_PAGE_ID, 0, 0, 6, 16),
            place("profiler_workflow", PROFILER_PAGE_ID, 0, 0, 6, 16),
            place("backups_workflow", BACKUPS_PAGE_ID, 0, 0, 6, 16),
            place("activity_workflow", ACTIVITY_PAGE_ID, 0, 0, 6, 16),
            place("server_settings_workflow", SERVER_SETTINGS_PAGE_ID, 0, 0, 6, 16),
            place("auth_workflow", "access", 0, 0, 6, 16),
            place("settings_profile", "settings", 0, 0, 6, 8),
            place("settings_effects", "settings", 0, 8, 6, 8),
        )

    private fun page(
        id: String,
        title: String,
        icon: String,
        order: Int,
    ) = UiPageDefinition(id, title, icon, order)

    private fun module(
        id: String,
        type: UiModuleType,
        title: String,
    ) = UiModuleInstance(id, type, title)

    private fun metric(
        id: String,
        title: String,
        primary: String,
        secondary: String? = null,
    ) = UiModuleInstance(id, UiModuleType.METRIC_CARD, title, UiModuleSettings(primary, secondary))

    private fun place(
        module: String,
        page: String,
        column: Int,
        row: Int,
        width: Int,
        height: Int,
    ) = UiPlacement(module, page, column, row, width, height)
}
