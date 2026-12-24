package dev.ilgax.venus.client.ui

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.auth.ServerKeyStore
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusModal
import dev.ilgax.venus.client.ui.component.VenusPopup
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.core.Animation
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.Ease
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.Spring
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.UiThemeRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusModalRequest
import dev.ilgax.venus.client.ui.core.VenusScale
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.layout.PanelSize
import dev.ilgax.venus.client.ui.layout.UiLayoutEngine
import dev.ilgax.venus.client.ui.layout.UiShellGeometry
import dev.ilgax.venus.client.ui.module.ActiveTransfersModule
import dev.ilgax.venus.client.ui.module.BaseUiModule
import dev.ilgax.venus.client.ui.module.ConsoleFeedModule
import dev.ilgax.venus.client.ui.module.MetricCardModule
import dev.ilgax.venus.client.ui.module.MetricHistoryPopup
import dev.ilgax.venus.client.ui.module.OnlinePlayersModule
import dev.ilgax.venus.client.ui.module.PageWorkflowModule
import dev.ilgax.venus.client.ui.module.ServerStatusModule
import dev.ilgax.venus.client.ui.module.StatGraphModule
import dev.ilgax.venus.client.ui.module.UiDataActions
import dev.ilgax.venus.client.ui.module.UiModule
import dev.ilgax.venus.client.ui.module.UiModuleRuntime
import dev.ilgax.venus.client.ui.module.UiScreenServices
import dev.ilgax.venus.client.ui.page.ComposeActivityPage
import dev.ilgax.venus.client.ui.page.ComposeAddonsPage
import dev.ilgax.venus.client.ui.page.ComposeAuthPage
import dev.ilgax.venus.client.ui.page.ComposeBackupsPage
import dev.ilgax.venus.client.ui.page.ComposeConsolePage
import dev.ilgax.venus.client.ui.page.ComposeEventsPage
import dev.ilgax.venus.client.ui.page.ComposeFilesPage
import dev.ilgax.venus.client.ui.page.ComposePlayersPage
import dev.ilgax.venus.client.ui.page.ComposeProfilerPage
import dev.ilgax.venus.client.ui.page.ComposeServerSettingsPage
import dev.ilgax.venus.client.ui.page.ComposeSettingsOverviewPage
import dev.ilgax.venus.client.ui.page.ConsoleParts
import dev.ilgax.venus.client.ui.page.FontSettingsPopup
import dev.ilgax.venus.client.ui.page.SettingsParts
import dev.ilgax.venus.client.ui.page.auth.AccessKeysModel
import dev.ilgax.venus.client.ui.page.console.ConsoleTab
import dev.ilgax.venus.client.ui.page.console.ConsoleTabs
import dev.ilgax.venus.client.ui.page.files.FilesModel
import dev.ilgax.venus.client.ui.page.players.PlayersPageHandle
import dev.ilgax.venus.client.ui.profile.FactoryUiProfile
import dev.ilgax.venus.client.ui.profile.NavigationPlacement
import dev.ilgax.venus.client.ui.profile.PanelPlaces
import dev.ilgax.venus.client.ui.profile.UiLayoutMode
import dev.ilgax.venus.client.ui.profile.UiModuleInstance
import dev.ilgax.venus.client.ui.profile.UiModuleType
import dev.ilgax.venus.client.ui.profile.UiPageDefinition
import dev.ilgax.venus.client.ui.profile.UiProfile
import dev.ilgax.venus.client.ui.profile.UiProfileRecovery
import dev.ilgax.venus.client.ui.profile.UiProfilesFile
import dev.ilgax.venus.client.ui.profile.UiShell
import dev.ilgax.venus.client.ui.profile.WindowAnchor
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.shell.ConfirmText
import dev.ilgax.venus.client.ui.shell.ConnectionPhase
import dev.ilgax.venus.client.ui.shell.ConnectionStatus
import dev.ilgax.venus.client.ui.shell.NavigationGroups
import dev.ilgax.venus.client.ui.shell.PageAttention
import dev.ilgax.venus.client.ui.shell.QuickJump
import dev.ilgax.venus.client.ui.shell.ToastStack
import dev.ilgax.venus.keybind.PanelKeybind
import dev.ilgax.venus.protocol.AccessKeyEntry
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.AccessState
import dev.ilgax.venus.state.AddonState
import dev.ilgax.venus.state.AlertKind
import dev.ilgax.venus.state.BackupState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

class ModularVenusScreen(
    private val services: UiScreenServices,
    val profile: UiProfile,
    private val safeMode: Boolean = false,
) : Screen(Component.translatable("screen.venus.panel")) {
    /** Venus draws with its own typeface; Minecraft's font is the fallback when Venus fonts are off. */
    private val uiFont: Font get() = UiRuntime.font()

    private val modules = linkedMapOf<String, UiModule>()
    private val pageScroll = mutableMapOf<String, Int>()
    private val dataRuntime =
        UiModuleRuntime(
            UiDataActions(
                subscribeStats = services.subscribeStats,
                requestPlayers = services.requestPlayerList,
                subscribeLogs = services.subscribeLogs,
                requestFiles = {
                    services.requestFileRoots()
                    Unit
                },
            ),
        )

    private lateinit var geometry: UiShellGeometry

    /** Where the panel was left on this server; safe mode starts clean. */
    private val place: PanelPlaces.Place? = if (safeMode) null else services.places?.of(SessionState.serverAddress)
    private var activePageId =
        (pageAfterEditor ?: place?.page)
            .also { pageAfterEditor = null }
            ?.takeIf { id -> profile.pages.any { it.id == id && it.visible } }
            ?: profile.pages
                .filter { it.visible }
                .minByOrNull { it.order }
                ?.id ?: profile.pages.first().id
    private var compact = false

    /** The profile's shell as it shows now: at the size the panel was dragged to, its menu arranged to fit. */
    private var shell: UiShell = profile.shell
    private var widthShare = place?.width ?: profile.shell.widthPercent
    private var heightShare = place?.height ?: profile.shell.heightPercent
    private var resizing = false
    private var pageContentHeight = 0
    private var modal: VenusModalRequest? = null

    // What has been typed into the open dialog, and which of its buttons Enter presses.
    private var modalTyped = ""
    private var modalFocus = VenusModal.FOCUS_CANCEL

    // The server key decision the trust dialog shows, so it opens once per decision.
    private var shownTrust: SessionState.PendingTrust? = null
    private var trustModal: VenusModalRequest? = null

    /** The floating popup over the panel: a metric's history or the font settings. */
    private var popup: VenusPopup? = null
    private var hiddenModuleIds: Set<String> = emptySet()
    private var playersPage: PlayersPageHandle? = null
    private val composePlayersPages = mutableListOf<ComposePlayersPage>()
    private val composeConsolePages = mutableListOf<ComposeConsolePage>()
    private val composeFilesPages = mutableListOf<ComposeFilesPage>()

    /** Which tab of the Console page is open. */
    private val consoleTabs = ConsoleTabs()
    private val composeAddonsPages = mutableListOf<ComposeAddonsPage>()
    private val composeServerSettingsPages = mutableListOf<ComposeServerSettingsPage>()
    private val composeBackupsPages = mutableListOf<ComposeBackupsPage>()
    private val composeProfilerPages = mutableListOf<ComposeProfilerPage>()
    private val composeEventsPages = mutableListOf<ComposeEventsPage>()
    private val composeAuthPages = mutableListOf<ComposeAuthPage>()
    private val composeActivityPages = mutableListOf<ComposeActivityPage>()
    private val composeSettingsPages = mutableListOf<ComposeSettingsOverviewPage>()
    private val toasts = ToastStack()
    private var activated = false

    /** Set while the panel is away for a link, its pages kept for when it comes back. */
    private var away = false

    // ---- Motion state ----
    private val openAnim = Animation(VenusDimensions.ANIM_OPEN_MS)

    // The top-bar logo traces itself along its curve on the first panel open of the game session, then spins.
    private val logoDraw = Animation(LOGO_DRAW_MS).apply { setImmediate(1f) }

    // Where the status pill and the banner's button were drawn last, for clicks and the pill's details.
    private var connectionBounds: Bounds? = null
    private var bannerActionBounds: Bounds? = null
    private var keyFingerprintCache: Pair<String, String?>? = null
    private var navTipIndex = -1
    private var navTipSince = 0L
    private var navLayoutCache: Pair<Triple<List<String>, Int, Int>, NavigationGroups.Vertical>? = null
    private val pageAnim = Animation(VenusDimensions.ANIM_PAGE_MS).apply { setImmediate(1f) }
    private val modalAnim = Animation(VenusDimensions.ANIM_MODAL_MS)
    private val popupAnim = Animation(VenusDimensions.ANIM_MODAL_MS)
    private val navHighlight = Spring(stiffness = 300f, damping = 27f)

    /** Which way the last page switch moved through the navigation: 1 forward (down or right), -1 back. */
    private var pageDirection = 1f
    private val navHover = mutableMapOf<String, Animation>()
    private val chromeHover = mutableMapOf<String, Animation>()

    /** The quick jump box while it is open (Ctrl+K), and where the pointer was, so only a moving pointer picks a line. */
    private var quickJump: QuickJump? = null
    private var quickJumpMouse = -1 to -1

    /** The parts of the top bar's path that go back when clicked, and how many levels each goes back. */
    private val pathParts = mutableListOf<Pair<Bounds, Int>>()

    internal fun initializeForJvmTest(
        width: Int,
        height: Int,
    ) {
        this.width = width
        this.height = height
        init()
    }

    override fun init() {
        // A panel that went to a link and never came back still holds its pages.
        leftForLink?.takeIf { it !== this }?.disposePages()
        leftForLink = null
        VenusEffects.ensureLoaded()
        // Venus' own GUI scale: when it differs from the window's, switch and take the new size.
        if (VenusScale.enter()) {
            width = minecraft.window.guiScaledWidth
            height = minecraft.window.guiScaledHeight
        }
        UiThemeRuntime.activate(profile.theme)
        Motion.configure(profile.behavior.animationsEnabled, profile.theme.animationScale)
        relayoutShell()
        if (modules.isEmpty()) buildModules()
        modules.values.flatMap(UiModule::children).forEach(::addRenderableWidget)
        // Those are all added now, also the ones made while the panel was open before.
        takeNewWidgets()
        layoutActiveModules()
        updateChildVisibility()
        if (!activated) {
            activateCurrentPage()
            openAnim.setImmediate(0f)
            openAnim.target = 1f
            if (!logoTraced) {
                logoTraced = true
                logoDraw.setImmediate(0f)
                logoDraw.target = 1f
            }
            when (services.profiles.loadResult.recovery) {
                UiProfileRecovery.BACKUP -> showToast("Recovered the last-good UI profiles backup", ToastKind.WARN, "Profiles restored")
                UiProfileRecovery.FACTORY ->
                    showToast(
                        "UI profiles were unreadable; Factory Default is active",
                        ToastKind.DANGER,
                        "Profiles reset",
                    )
                UiProfileRecovery.NONE -> Unit
            }
            activated = true
        } else if (away) {
            activateCurrentPage()
        }
        away = false
        popup?.let { it.layout(popupBounds(it)) }
        navHighlight.snap(navigationTargetPosition())
    }

    private fun layoutShell() {
        // Sizes go by the panel, not the window, so dragging it smaller rearranges it too.
        val margins = profile.shell.margin * 2
        val panelWidth = ((width - margins) * widthShare).toInt() + margins
        val panelHeight = ((height - margins) * heightShare).toInt() + margins
        val size = PanelSize.of(panelWidth)
        compact = PanelSize.compactLayout(panelWidth, panelHeight)
        shell = size.adapt(profile.shell.copy(widthPercent = widthShare, heightPercent = heightShare))
        navLayoutCache = null
        geometry =
            UiLayoutEngine.shell(
                width,
                height,
                shell,
                size.adapt(profile.theme),
                compact,
                chromeWidth = (if (safeMode) RESET_OFFSET else CLOSE_OFFSET) + 6,
                chromeHeight = CHROME_SIZE + 12,
            )
    }

    /** The Scale setting changed while the panel is open: switch scale and lay everything out at the new size. */
    private fun applyScaleChange() {
        if (!VenusScale.enter()) return
        width = minecraft.window.guiScaledWidth
        height = minecraft.window.guiScaledHeight
        relayout()
    }

    /** Lays the shell out again, and starts and stops modules when that swaps the normal and compact layouts. */
    private fun relayoutShell() {
        // Nothing is running yet, or any more: init starts what the layout shows.
        if (!activated || away) {
            layoutShell()
            return
        }
        val before = activeModules()
        layoutShell()
        val after = activeModules()
        if (before.toSet() == after.toSet()) return
        (before - after.toSet()).forEach(UiModule::onDeactivate)
        (after - before.toSet()).forEach(UiModule::onActivate)
        activateData(after)
    }

    /** Asks the server for what [shown] needs, once the session is authenticated. */
    private fun activateData(shown: Collection<UiModule>) {
        dataRuntime.activate(shown.map(UiModule::instance), SessionState.sessionActive)
    }

    /** Everything again at the panel's new size. */
    private fun relayout() {
        relayoutShell()
        layoutActiveModules()
        val scroll = pageScroll[activePageId] ?: 0
        if (scroll > maxPageScroll()) {
            pageScroll[activePageId] = maxPageScroll()
            layoutActiveModules()
        }
        updateChildVisibility()
        popup?.let { it.layout(popupBounds(it)) }
        navHighlight.snap(navigationTargetPosition())
    }

    // ---- Resizing ----

    private val anchoredRight: Boolean
        get() = shell.anchor in setOf(WindowAnchor.TOP_RIGHT, WindowAnchor.RIGHT, WindowAnchor.BOTTOM_RIGHT)

    /** The corner the panel is resized by: bottom right, or bottom left when the panel hangs on the right edge. */
    private fun gripBounds(): Bounds {
        val window = geometry.window
        val x = if (anchoredRight) window.x else window.right - GRIP_SIZE
        return Bounds(x, window.bottom - GRIP_SIZE, GRIP_SIZE, GRIP_SIZE)
    }

    /** Sizes the panel so its grip follows the pointer; near the full size it snaps to it. */
    private fun resizeTo(
        mouseX: Int,
        mouseY: Int,
    ) {
        val margin = profile.shell.margin
        val w =
            when (shell.anchor) {
                WindowAnchor.TOP_LEFT, WindowAnchor.LEFT, WindowAnchor.BOTTOM_LEFT -> mouseX - margin
                WindowAnchor.TOP, WindowAnchor.CENTER, WindowAnchor.BOTTOM -> (mouseX - width / 2) * 2
                WindowAnchor.TOP_RIGHT, WindowAnchor.RIGHT, WindowAnchor.BOTTOM_RIGHT -> width - margin - mouseX
            }
        val h =
            when (shell.anchor) {
                WindowAnchor.TOP_LEFT, WindowAnchor.TOP, WindowAnchor.TOP_RIGHT -> mouseY - margin
                WindowAnchor.LEFT, WindowAnchor.CENTER, WindowAnchor.RIGHT -> (mouseY - height / 2) * 2
                // Hanging on the bottom edge, the grip's corner can't move: the height stays.
                WindowAnchor.BOTTOM_LEFT, WindowAnchor.BOTTOM, WindowAnchor.BOTTOM_RIGHT -> null
            }
        widthShare = share(w, width - margin * 2, UiLayoutEngine.MIN_WINDOW_WIDTH)
        if (h != null) heightShare = share(h, height - margin * 2, UiLayoutEngine.MIN_WINDOW_HEIGHT)
        relayout()
    }

    private fun share(
        size: Int,
        available: Int,
        minimum: Int,
    ): Float {
        val room = available.coerceAtLeast(1).toFloat()
        val share = (size / room).coerceIn(maxOf(PanelPlaces.MIN_SHARE, minimum / room).coerceAtMost(1f), 1f)
        return if (share > SNAP_FULL) 1f else share
    }

    /** A double click on the grip: back to the profile's own size, and nothing remembered. */
    private fun resetSize() {
        widthShare = profile.shell.widthPercent
        heightShare = profile.shell.heightPercent
        relayout()
        remember { it.copy(width = null, height = null) }
    }

    private fun remember(change: (PanelPlaces.Place) -> PanelPlaces.Place) {
        if (!safeMode) services.places?.remember(SessionState.serverAddress, change)
    }

    private fun renderGrip(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val b = gripBounds()
        val hot = resizing || b.contains(mouseX, mouseY)
        val color = if (hot) VenusTheme.ACCENT else VenusDraw.withAlpha(VenusTheme.TEXT_MUTED, 0.6f)
        // Three dots in the corner's triangle.
        for ((dx, dy) in listOf(4 to 4, 8 to 4, 4 to 8)) {
            val x = if (anchoredRight) b.x + dx else b.right - dx - 2
            VenusDraw.rect(graphics, x, b.bottom - dy - 2, 2, 2, color)
        }
    }

    private fun renderGripTip(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (resizing || modal != null || popup != null || !gripBounds().contains(mouseX, mouseY)) return
        val line = "Drag to resize · double-click to reset"
        val x = if (anchoredRight) gripBounds().right else gripBounds().x - uiFont.width(line) - VenusSpacing.SM * 2
        VenusDraw.tooltip(graphics, uiFont, listOf(line), x.coerceAtLeast(2), gripBounds().y)
    }

    private fun buildModules() {
        profile.modules.forEach { instance ->
            modules[instance.id] = createModule(instance)
        }
    }

    private fun createModule(instance: UiModuleInstance): UiModule =
        when (instance.type) {
            UiModuleType.SERVER_STATUS -> ServerStatusModule(instance)
            UiModuleType.METRIC_CARD -> MetricCardModule(instance, ::onCardAction, services.requestStatHistory)
            UiModuleType.STAT_GRAPH -> StatGraphModule(instance)
            UiModuleType.ONLINE_PLAYERS -> OnlinePlayersModule(instance, ::openPlayers)
            UiModuleType.ACTIVE_TRANSFERS -> ActiveTransfersModule(instance)
            UiModuleType.CONSOLE_FEED -> ConsoleFeedModule(instance, ::openConsole)
            UiModuleType.PLAYERS_WORKFLOW -> playersModule(instance)
            UiModuleType.FILES_WORKFLOW -> filesModule(instance)
            UiModuleType.CONSOLE_WORKFLOW -> consoleModule(instance)
            UiModuleType.AUTH_WORKFLOW -> authModule(instance)
            UiModuleType.SETTINGS_WORKFLOW ->
                settingsModule(instance, SettingsParts.FULL, onThemeChange = ::reapplyTheme, onFontSettings = ::openFontSettings)
            UiModuleType.CONSOLE_LOG -> consoleModule(instance, ConsoleParts.LOG)
            UiModuleType.CONSOLE_INPUT -> consoleModule(instance, ConsoleParts.INPUT)
            UiModuleType.SETTINGS_PROFILE ->
                settingsModule(instance, SettingsParts.PROFILE, onThemeChange = ::reapplyTheme, onFontSettings = ::openFontSettings)
            UiModuleType.SETTINGS_EFFECTS -> settingsModule(instance, SettingsParts.EFFECTS)
            UiModuleType.ADDONS_WORKFLOW -> addonsModule(instance)
            UiModuleType.EVENTS_WORKFLOW -> eventsModule(instance)
            UiModuleType.PROFILER_WORKFLOW -> profilerModule(instance)
            UiModuleType.BACKUPS_WORKFLOW -> backupsModule(instance)
            UiModuleType.ACTIVITY_WORKFLOW -> activityModule(instance)
            UiModuleType.SERVER_SETTINGS_WORKFLOW -> serverSettingsModule(instance)
        }

    private fun serverSettingsModule(instance: UiModuleInstance): UiModule {
        val settingsConfirm: (String, String, () -> Unit, ModalKind) -> Unit =
            { title, message, action, kind -> showConfirm(title, message, action, kind) }
        val settingsToast: (ToastKind, String, String) -> Unit = { kind, title, message -> showToast(message, kind, title) }
        val page = ComposeServerSettingsPage(services.serverSettings, services.configFiles, settingsConfirm, settingsToast)
        composeServerSettingsPages += page
        return PageWorkflowModule(instance, page, page::widgets)
    }

    /**
     * The Settings overview (and its Profile and Effects cards). The page holds the font popup itself
     * when it has room; otherwise it asks for the screen's popup through [onFontSettings].
     */
    private fun settingsModule(
        instance: UiModuleInstance,
        parts: SettingsParts,
        onThemeChange: () -> Unit = {},
        onFontSettings: () -> Unit = {},
    ): UiModule {
        val page =
            ComposeSettingsOverviewPage(
                { profile.name },
                ::openEditor,
                parts,
                onThemeChange,
                onFontSettings,
                services.alertThresholdChanged,
            )
        composeSettingsPages += page
        return PageWorkflowModule(instance, page, dragHandler = page::mouseDragged)
    }

    private fun authModule(instance: UiModuleInstance): UiModule {
        val decide = { id: String, allow: Boolean ->
            accessRequest = services.access.decide(id, allow).ifBlank { null }
        }
        // The answer to a revoke is toasted like the answer to a decision.
        val revoke = { key: AccessKeyEntry ->
            openModal(AccessKeysModel.revokeRequest(key) { accessRequest = services.access.revoke(key.fingerprint).ifBlank { null } })
        }
        val page =
            ComposeAuthPage(
                { decide(it, true) },
                { decide(it, false) },
                { decide(it, true) },
                { services.access.requestKeys() },
                revoke,
            )
        composeAuthPages += page
        return PageWorkflowModule(instance, page)
    }

    private fun activityModule(instance: UiModuleInstance): UiModule {
        val page = ComposeActivityPage(services.activity) { instance.settings.showPlayerHeads }
        composeActivityPages += page
        return PageWorkflowModule(instance, page, page::widgets)
    }

    private fun backupsModule(instance: UiModuleInstance): UiModule {
        val backupsConfirm: (String, String, () -> Unit, ModalKind) -> Unit =
            { title, message, action, kind -> showConfirm(title, message, action, kind) }
        val backupsToast: (ToastKind, String, String) -> Unit = { kind, title, message -> showToast(message, kind, title) }
        val backupsFailed: (
            String,
            String,
            () -> Unit,
        ) -> Unit = { title, message, retry -> showToast(message, ToastKind.DANGER, title, retry) }
        val backupsConfirmRestore: (String, String, () -> Unit) -> Unit = { title, message, action ->
            val name = ConfirmText.required(title)
            openModal(VenusModalRequest(ModalKind.IRREVERSIBLE, title, message, "Restore", onConfirm = action, requiredText = name))
        }
        val page =
            ComposeBackupsPage(
                services.backups,
                services.events.save,
                backupsConfirm,
                backupsToast,
                backupsFailed,
                backupsConfirmRestore,
                services.events.requestRules,
            )
        composeBackupsPages += page
        return PageWorkflowModule(instance, page, page::widgets)
    }

    private fun profilerModule(instance: UiModuleInstance): UiModule {
        val profilerConfirm: (String, String, () -> Unit, ModalKind) -> Unit =
            { title, message, action, kind -> showConfirm(title, message, action, kind) }
        val profilerToast: (ToastKind, String, String) -> Unit = { kind, title, message -> showToast(message, kind, title) }
        val page = ComposeProfilerPage(services.profiler, profilerConfirm, profilerToast)
        composeProfilerPages += page
        return PageWorkflowModule(instance, page)
    }

    /** The Events page and its block editor. */
    private fun eventsModule(instance: UiModuleInstance): UiModule {
        val eventsConfirm: (String, String, () -> Unit, ModalKind) -> Unit =
            { title, message, action, kind -> showConfirm(title, message, action, kind) }
        val eventsToast: (ToastKind, String, String) -> Unit = { kind, title, message -> showToast(message, kind, title) }
        val eventsUndo: (String, String, () -> Unit) -> Unit = { title, message, undo ->
            showToast(message, ToastKind.SUCCESS, title, undo, ToastStack.UNDO)
        }
        val page = ComposeEventsPage(services.events, eventsConfirm, eventsToast, eventsUndo)
        composeEventsPages += page
        return PageWorkflowModule(instance, page, page::widgets, dragHandler = page::mouseDragged)
    }

    private fun addonsModule(instance: UiModuleInstance): UiModule {
        val addonConfirm: (String, String, () -> Unit, ModalKind) -> Unit =
            { title, message, action, kind -> showConfirm(title, message, action, kind) }
        val addonToast: (ToastKind, String, String) -> Unit = { kind, title, message -> showToast(message, kind, title) }
        val addonFailed: (
            String,
            String,
            () -> Unit,
        ) -> Unit = { title, message, retry -> showToast(message, ToastKind.DANGER, title, retry) }
        val page = ComposeAddonsPage(services.addons, addonConfirm, addonToast, addonFailed)
        composeAddonsPages += page
        return PageWorkflowModule(instance, page, page::widgets)
    }

    private fun playersModule(instance: UiModuleInstance): UiModule {
        val page =
            ComposePlayersPage(
                services.requestPlayerList,
                services.requestPlayerDetail,
                services.sendPlayerAction,
                { instance.settings.showPlayerHeads },
                ::confirmDanger,
                services.sendPlayerAdd,
                undo = { message, undo -> showToast(message, ToastKind.SUCCESS, null, undo, ToastStack.UNDO) },
                serverLists = services.serverLists,
            )
        playersPage = page
        composePlayersPages += page
        return PageWorkflowModule(instance, page, page::widgets, page::keyPressed)
    }

    private fun confirmDanger(
        title: String,
        message: String,
        action: () -> Unit,
    ) = showConfirm(title, message, action, ModalKind.DANGER)

    private fun filesModule(instance: UiModuleInstance): UiModule {
        val fileConfirm: (String, String, () -> Unit, ModalKind) -> Unit =
            { title, message, action, kind -> showConfirm(title, message, action, kind) }
        val fileToast: (ToastKind, String, String) -> Unit = { kind, title, message -> showToast(message, kind, title) }
        val page =
            ComposeFilesPage(
                services.requestFileRoots,
                services.requestFileList,
                services.sendFileAction,
                services.uploadFile,
                services.downloadFile,
                services.openFileEditor,
                services.saveEditedFile,
                services.cancelFileTransfer,
                fileConfirm,
                fileToast,
                services.saveFileRoot,
                services.fileTools,
            )
        composeFilesPages += page
        return PageWorkflowModule(instance, page, page::widgets, page::keyPressed, page::charTyped, page::mouseDragged)
    }

    private fun consoleModule(
        instance: UiModuleInstance,
        parts: ConsoleParts = ConsoleParts.FULL,
    ): UiModule {
        val page =
            ComposeConsolePage(
                services.sendConsoleCommand,
                services.subscribeLogs,
                { instance.settings.consoleHistoryLimit },
                parts,
                services.requestCompletions,
                consoleTabs,
                services.chat,
                services.serverLogs,
                ::openPlayers,
            )
        composeConsolePages += page
        return PageWorkflowModule(
            instance,
            page,
            page::widgets,
            page::keyPressed,
            dragHandler = page::mouseDragged,
            // The command box of a split layout makes way for the Chat and Logs tabs.
            hiddenWhen = { parts == ConsoleParts.INPUT && consoleTabs.tab != ConsoleTab.LIVE && showsConsoleTabs() },
        )
    }

    /** Whether the open page has a console log, which carries the Live, Chat and Logs tabs. */
    private fun showsConsoleTabs(): Boolean =
        activeModules().any { it.instance.type == UiModuleType.CONSOLE_LOG || it.instance.type == UiModuleType.CONSOLE_WORKFLOW }

    private fun layoutActiveModules() {
        val content = geometry.content.inset(profile.theme.contentPadding)
        val fullLayout = if (compact) profile.compactLayout else profile.normalLayout
        // Modules with nothing to show (e.g. Active Transfers when idle) give their grid space away.
        hiddenModuleIds = modules.values.filter { it.hidden }.mapTo(mutableSetOf()) { it.instance.id }
        val layout = fullLayout.copy(placements = fullLayout.placements.filterNot { it.moduleId in hiddenModuleIds })
        val mode = if (compact) UiLayoutMode.COMPACT else UiLayoutMode.NORMAL
        val placements = layout.placements.filter { it.pageId == activePageId && it.visible }
        val sole = placements.singleOrNull()?.let { modules[it.moduleId] }
        if (sole != null && sole.instance.type.singleton) {
            // A lone workflow (Players, Console, ...) owns its page and pads itself.
            sole.layout(geometry.content)
            pageContentHeight = geometry.content.height
            return
        }
        val pageGeometry =
            UiLayoutEngine.modules(
                content,
                layout,
                activePageId,
                mode,
                profile.theme.spacing,
                fittedRowHeight(content, placements),
                pageScroll[activePageId] ?: 0,
            )
        pageContentHeight = pageGeometry.totalHeight
        pageGeometry.modules.forEach { (id, bounds) -> modules[id]?.layout(bounds) }
    }

    /** Let grid rows breathe (up to 1.5x) so short pages fill tall windows instead of pooling empty space. */
    private fun fittedRowHeight(
        content: Bounds,
        placements: List<dev.ilgax.venus.client.ui.profile.UiPlacement>,
    ): Int {
        val base = profile.theme.rowHeight
        val rows = placements.maxOfOrNull { it.row + it.height } ?: return base
        val fitted = (content.height - profile.theme.spacing * (rows - 1)) / rows
        // Pages built only from page-sized cards (Console log + command box, Settings cards)
        // fit the window exactly, like the single-workflow pages they replace, instead of scrolling.
        val pageParts = placements.all { modules[it.moduleId]?.instance?.type?.singleton == true }
        if (pageParts) return fitted.coerceAtLeast(MIN_FITTED_ROW)
        return fitted.coerceIn(base, base * 3 / 2)
    }

    private fun activateCurrentPage() {
        val active = activeModules()
        active.forEach(UiModule::onActivate)
        activateData(active)
        updateChildVisibility()
    }

    private fun deactivateCurrentPage() {
        activeModules().forEach(UiModule::onDeactivate)
    }

    private fun activeModules(): List<UiModule> {
        val layout = if (compact) profile.compactLayout else profile.normalLayout
        return layout.placements
            .asSequence()
            .filter { it.pageId == activePageId && it.visible }
            .mapNotNull { modules[it.moduleId] }
            .toList()
    }

    /**
     * Pages focus their text boxes directly (EditBox.setFocused), which never tells the
     * Screen; typed characters go to the Screen's focused child, so hand it the box.
     */
    private fun syncInputFocus() {
        // A page also hides or blurs a box on its own. The Screen would go on holding it as focused and, since
        // setFocused ignores the child it already has, a click could never give that box the keyboard back.
        if ((focused as? net.minecraft.client.gui.components.EditBox)?.isFocused == false) setFocused(null)
        val box =
            visibleModules()
                .flatMap(UiModule::children)
                .filterIsInstance<net.minecraft.client.gui.components.EditBox>()
                .firstOrNull { it.visible && it.isFocused }
        if (box != null && focused !== box) focused = box
    }

    private fun takeNewWidgets(): List<net.minecraft.client.gui.components.AbstractWidget> =
        modules.values.filterIsInstance<PageWorkflowModule>().flatMap {
            it.page.compose
                ?.takeNewWidgets()
                .orEmpty()
        }

    /** Placed modules that currently have something to show. */
    private fun visibleModules(): List<UiModule> = activeModules().filterNot { it.instance.id in hiddenModuleIds }

    /** Re-flow the page when a module starts or stops hiding itself. */
    private fun refreshHiddenModules() {
        val hidden = modules.values.filter { it.hidden }.mapTo(mutableSetOf()) { it.instance.id }
        if (hidden == hiddenModuleIds) return
        layoutActiveModules()
        updateChildVisibility()
        // A box that just went away must not keep the keyboard.
        pageModules().filter { it.hidden }.forEach { module ->
            module.page.compose?.blurFocus()
            if (focused in module.children()) setFocused(null)
        }
    }

    private fun updateChildVisibility() {
        val activeIds = activeModules().mapTo(mutableSetOf()) { it.instance.id }
        modules.values.forEach { module ->
            module.children().forEach { it.visible = module.instance.id in activeIds && !module.hidden }
        }
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    override fun extractRenderState(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        Motion.frame()
        if (VenusScale.takeChange()) applyScaleChange()
        refreshHiddenModules()
        // The session can come up, or drop, while the panel is open.
        activateData(activeModules())
        syncInputFocus()
        val pathShown = shell.showTitle && geometry.topBar.height > 0
        pageModules().forEach { it.page.showPath(pathShown) }
        markNeedsSeen()
        pollAccess()
        pollRestore()
        openAnim.tickFrame()
        pageAnim.tickFrame()
        modalAnim.tickFrame()
        popupAnim.tickFrame()
        // While a popup floats above the panel, the panel underneath shows no hover states.
        val panelX = if (popup != null) -1 else mouseX
        val panelY = if (popup != null) -1 else mouseY
        val open = openAnim.eased(Ease::standard)
        val window = geometry.window
        val radius = VenusTheme.RADIUS + 3

        renderBackdrop(graphics, open)

        val pose = UiRuntime.pose(graphics)
        pose.pushMatrix()
        val scale = 0.965f + 0.035f * open
        pose.translate(window.centerX.toFloat(), window.centerY.toFloat() + (1f - open) * 12f)
        pose.scale(scale, scale)
        pose.translate(-window.centerX.toFloat(), -window.centerY.toFloat())

        VenusDraw.shadow(graphics, window, spread = 16, strength = 0.6f * open, radius = radius, offsetY = 6)
        VenusDraw.roundRect(graphics, window, VenusTheme.WINDOW, radius)
        renderTopBarSurface(graphics, radius)
        renderAmbientGlow(graphics, window, radius)
        VenusDraw.roundOutline(graphics, window, VenusTheme.BORDER, radius)
        renderTopBar(graphics, panelX, panelY)
        renderNavigation(graphics, panelX, panelY)
        renderChrome(graphics, panelX, panelY)

        val content = geometry.content
        graphics.enableScissor(content.x, content.y, content.right, content.bottom)
        val page = pageAnim.eased(Ease::outCubic)
        pose.pushMatrix()
        // The new page slides in from the side the highlight is heading to.
        val slide = (1f - page) * 8f * pageDirection
        if (shell.navigationPlacement.isVertical()) pose.translate(0f, slide) else pose.translate(slide, 0f)
        visibleModules().forEach { it.render(graphics, uiFont, panelX, panelY, partialTick) }
        // Pages that make text boxes as they need them have theirs added before the widgets are drawn.
        takeNewWidgets().filterNot(children()::contains).forEach(::addRenderableWidget)
        super.extractRenderState(graphics, panelX, panelY, partialTick)
        pose.popMatrix()
        val reveal = ((openAnim.value - 0.3f) / 0.7f).coerceIn(0f, 1f)
        val veil = maxOf(1f - page, 1f - Ease.outCubic(reveal))
        if (veil > 0.01f) VenusDraw.rect(graphics, content, VenusDraw.withAlpha(VenusTheme.WINDOW, veil))
        if (sessionVeiled()) {
            // Last known data stays visible, greyed, under one banner that says why.
            VenusDraw.rect(graphics, content, VenusDraw.withAlpha(VenusTheme.WINDOW, STALE_VEIL))
            renderSessionBanner(graphics, panelX, panelY)
        } else {
            bannerActionBounds = null
        }
        graphics.disableScissor()
        renderGrip(graphics, panelX, panelY)
        if (modal == null &&
            content.contains(panelX, panelY)
        ) {
            visibleModules().forEach { it.renderOverlay(graphics, uiFont, panelX, panelY) }
        }
        pose.popMatrix()

        renderPopup(graphics, mouseX, mouseY, partialTick)
        syncTrustDialog()
        renderModal(graphics, mouseX, mouseY)
        renderToasts(graphics, mouseX, mouseY)
        renderQuickJump(graphics, mouseX, mouseY)
        renderConnectionDetails(graphics, mouseX, mouseY)
        renderNavigationTip(graphics, mouseX, mouseY)
        renderGripTip(graphics, mouseX, mouseY)
    }

    private fun renderBackdrop(
        graphics: GuiGraphicsExtractor,
        open: Float,
    ) {
        val opacity = shell.backgroundOpacity * open
        graphics.fill(0, 0, width, height, VenusDraw.withAlpha(VenusTheme.BACKGROUND, opacity))
        if (!VenusEffects.glow) return
        // A faint dusk wash: rose at the top fading to nothing, gold rising from below.
        VenusDraw.vGradient(
            graphics,
            Bounds(0, 0, width, height / 2),
            VenusDraw.withAlpha(VenusTheme.ACCENT_2, 0.05f * open),
            VenusDraw.withAlpha(VenusTheme.ACCENT_2, 0f),
        )
        VenusDraw.vGradient(
            graphics,
            Bounds(0, height / 2, width, height - height / 2),
            VenusDraw.withAlpha(VenusTheme.ACCENT, 0f),
            VenusDraw.withAlpha(VenusTheme.ACCENT, 0.04f * open),
        )
    }

    /** Top bar fill in the profile's top-bar color, rounded only where it meets the window corners. */
    private fun renderTopBarSurface(
        graphics: GuiGraphicsExtractor,
        radius: Int,
    ) {
        val bar = geometry.topBar
        if (bar.height <= 0) return
        VenusDraw.roundRect(graphics, bar, VenusTheme.TOP_BAR, radius)
        VenusDraw.rect(graphics, bar.x, bar.y + radius, bar.width, bar.height - radius, VenusTheme.TOP_BAR)
    }

    /** Soft light pooling from the top edge of the window, plus the gold→rose rim. */
    private fun renderAmbientGlow(
        graphics: GuiGraphicsExtractor,
        window: Bounds,
        radius: Int,
    ) {
        if (!VenusEffects.glow) return
        val glowHeight = (window.height / 3).coerceAtMost(120)
        VenusDraw.roundGradient(
            graphics,
            Bounds(window.x + 1, window.y + 1, window.width - 2, glowHeight),
            VenusDraw.withAlpha(VenusTheme.ACCENT, 0.035f),
            VenusDraw.withAlpha(VenusTheme.ACCENT, 0f),
            radius - 1,
        )
        val rim = Bounds(window.x + radius + 6, window.y, window.width - radius * 2 - 12, 1)
        VenusDraw.hGradient3(
            graphics,
            rim,
            VenusDraw.withAlpha(VenusTheme.ACCENT, 0f),
            VenusDraw.withAlpha(VenusDraw.blendColor(VenusTheme.ACCENT, VenusTheme.ACCENT_2, 0.5f), 0.75f),
            VenusDraw.withAlpha(VenusTheme.ACCENT_2, 0f),
            step = 3,
        )
    }

    private fun renderTopBar(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val bar = geometry.topBar
        pathParts.clear()
        if (bar.height > 0) {
            val textY = bar.centerY - uiFont.lineHeight / 2 + 1
            var x = bar.x + 14
            if (shell.showLogo) {
                logoDraw.tickFrame()
                // Reduced effects: the logo is drawn whole and stays still.
                val still = Motion.reduced
                val drawn = if (still) 1f else logoDraw.eased(Ease::outCubic)
                if (drawn >= 1f && logoSpinStart < 0L) logoSpinStart = Motion.timeMs
                val spin = if (still || logoSpinStart < 0L) 0f else VenusIcons.logoSpin(Motion.timeMs - logoSpinStart)
                VenusIcons.logo(graphics, x + 7, bar.centerY, 5, drawn = drawn, spin = spin)
                x += 24
            }
            if (shell.showTitle) {
                x += VenusDraw.eyebrow(graphics, uiFont, "Venus", x, textY, VenusTheme.TEXT)
                val page = visiblePages().firstOrNull { it.id == activePageId }
                if (page != null) {
                    VenusDraw.text(graphics, uiFont, "/", x + 6, textY, VenusTheme.TEXT_DISABLED)
                    x = renderPath(graphics, page.title, x + 16, textY, mouseX, mouseY)
                }
            }
            if (safeMode) {
                VenusDraw.chip(graphics, uiFont, "SAFE MODE", x + 10, bar.centerY - (uiFont.lineHeight + 5) / 2, VenusTheme.WARNING)
            }
            if (shell.showServerName || shell.showConnectionState) {
                renderConnection(graphics, (if (safeMode) resetBounds() else closeBounds()).x - 10, bar.centerY, mouseX, mouseY)
            } else {
                connectionBounds = null
            }
            VenusDraw.fadedSeparator(graphics, bar.x + 8, bar.bottom - 1, bar.width - 16, VenusTheme.BORDER_BRIGHT)
        }
    }

    /** The window's own buttons; drawn after the navigation, which hosts them when the top bar is hidden. */
    private fun renderChrome(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (safeMode) renderChromeButton(graphics, "reset", resetBounds(), "Use Default", null, mouseX, mouseY)
        renderChromeButton(graphics, "close", closeBounds(), null, "close", mouseX, mouseY, danger = true)
    }

    /**
     * Right-aligned status pill: a state dot, one word (Connected / Authenticating / Offline) and the
     * live TPS. Hovering shows the details; clicking opens the Dashboard.
     */
    private fun renderConnection(
        graphics: GuiGraphicsExtractor,
        right: Int,
        centerY: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val phase = ConnectionStatus.phase(SessionState.handshakeState)
        val active = phase == ConnectionPhase.CONNECTED
        val color =
            when (phase) {
                ConnectionPhase.CONNECTED -> VenusTheme.SUCCESS
                ConnectionPhase.AUTHENTICATING -> VenusTheme.WARNING
                ConnectionPhase.OFFLINE -> VenusTheme.TEXT_DISABLED
            }
        val word = ConnectionStatus.word(phase, connectionProblem())
        val tps = ConnectionStatus.tps(phase, SessionState.latestStats?.tps)
        val h = uiFont.lineHeight + 7
        val dot = shell.showConnectionState
        val gap = Space.SM
        val w = uiFont.width(word) + (tps?.let { uiFont.width(it) + gap * 2 + 1 } ?: 0) + (if (dot) 24 else 14)
        val b = Bounds(right - w, centerY - h / 2, w, h)
        connectionBounds = b
        val hover = chromeHover.getOrPut("status") { Animation(VenusDimensions.ANIM_HOVER_MS) }
        hover.target = if (b.contains(mouseX, mouseY)) 1f else 0f
        hover.tickFrame()
        val fill = VenusDraw.blendColor(VenusDraw.withAlpha(VenusTheme.RAISED, 0.8f), VenusTheme.HOVER, hover.eased())
        VenusDraw.card(graphics, b, fill, VenusTheme.BORDER, h / 2)
        var tx = b.x + 7
        if (dot) {
            VenusDraw.pulseDot(graphics, b.x + 10, b.centerY, color, if (active) Motion.phase(1800f) else 0f, 2)
            tx = b.x + 17
        }
        val ty = b.centerY - uiFont.lineHeight / 2 + 1
        VenusDraw.text(graphics, uiFont, word, tx, ty, if (active) VenusTheme.TEXT else VenusTheme.TEXT_MUTED)
        if (tps != null) {
            val sx = tx + uiFont.width(word) + gap
            VenusDraw.rect(graphics, sx, b.y + 4, 1, b.height - 8, VenusTheme.BORDER)
            VenusDraw.text(graphics, uiFont, tps, sx + gap + 1, ty, VenusTheme.TEXT_MUTED)
        }
    }

    /** The status pill's details, below it and right-aligned to it. */
    private fun renderConnectionDetails(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val b = connectionBounds ?: return
        if (modal != null || popup != null || quickJump != null || !b.contains(mouseX, mouseY)) return
        val address = SessionState.serverAddress
        val lines =
            ConnectionStatus.details(
                ConnectionStatus.phase(SessionState.handshakeState),
                SessionState.serverListName,
                address,
                SessionState.serverProtocol.version.takeIf { SessionState.sessionActive },
                pingMs(),
                serverKeyFingerprint(address),
                connectionProblem(),
            )
        val pad = VenusSpacing.SM
        val w = lines.maxOf { uiFont.width(it) } + pad * 2
        val h = uiFont.lineHeight * lines.size + pad * 2
        // VenusDraw.tooltip draws upwards from its y, so aim at the bottom edge below the pill.
        VenusDraw.tooltip(graphics, uiFont, lines, (b.right - w).coerceAtLeast(2), b.bottom + 4 + h)
    }

    private fun connectionProblem() = ConnectionStatus.problem(SessionState.signInError, SessionState.untrustedKey)

    /** This player's ping to the server, from Minecraft's player list; null when unknown. */
    private fun pingMs(): Int? =
        runCatching {
            val player = minecraft.player ?: return null
            minecraft.connection?.getPlayerInfo(player.uuid)?.latency
        }.getOrNull()

    /** After a short rest on a sidebar item, a tooltip with its name and Ctrl+number shortcut. */
    private fun renderNavigationTip(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val pages = visiblePages()
        val index =
            if (modal != null || popup != null || quickJump != null) {
                -1
            } else {
                pages.indices.firstOrNull { navigationItemBounds(it).contains(mouseX, mouseY) } ?: -1
            }
        if (index != navTipIndex) {
            navTipIndex = index
            navTipSince = System.currentTimeMillis()
        }
        if (index < 0) return
        val labelled = navigationLabelled(index)
        // A tip that would only repeat a label shown in full says nothing.
        if (labelled && index >= PAGE_KEYS.size && needFor(pages[index].id) == null) return
        // Without labels the tooltip is the only name an icon has, so it comes sooner.
        val delay = if (labelled) NAV_TIP_DELAY_MS else ICON_TIP_DELAY_MS
        if (System.currentTimeMillis() - navTipSince < delay) return
        val shortcut = if (index < PAGE_KEYS.size) " · Ctrl+${index + 1}" else ""
        val line = pages[index].title + shortcut + (needFor(pages[index].id)?.let { " · ${it.reason}" } ?: "")
        val b = navigationItemBounds(index)
        val pad = VenusSpacing.SM
        val h = uiFont.lineHeight + pad * 2
        val w = uiFont.width(line) + pad * 2
        // On the side of the menu that faces the page, and never past the window's edge. [y] is the tip's bottom.
        val (x, y) =
            when (shell.navigationPlacement) {
                NavigationPlacement.LEFT -> b.right + 6 to b.centerY + h / 2
                NavigationPlacement.RIGHT -> b.x - 6 - w to b.centerY + h / 2
                NavigationPlacement.TOP -> b.x to b.bottom + 4 + h
                NavigationPlacement.BOTTOM -> b.x to b.y - 4
            }
        VenusDraw.tooltip(graphics, uiFont, listOf(line), x.coerceAtMost(width - w), y)
    }

    /** Whether navigation item [index] shows its name beside its icon. */
    private fun navigationLabelled(index: Int): Boolean {
        if (!shell.showNavigationLabels) return false
        if (shell.navigationPlacement.isVertical()) return true
        return VenusIcons.SIZE + NAV_LABEL_ROOM + uiFont.width(visiblePages()[index].title) <= navigationItemBounds(index).width
    }

    /** The trusted key's short fingerprint for [address], read once per address. */
    private fun serverKeyFingerprint(address: String?): String? {
        if (address == null) return null
        keyFingerprintCache?.let { (cached, print) -> if (cached == address) return print }
        val print =
            runCatching {
                val parsed =
                    net.minecraft.client.multiplayer.resolver.ServerAddress
                        .parseString(address)
                ConnectionStatus.shortFingerprint(ServerKeyStore.getStoredKey(ServerKeyStore.normalizeHost(parsed.host), parsed.port))
            }.getOrNull()
        keyFingerprintCache = address to print
        return print
    }

    /** Whether the active page needs the server and the session isn't live, so its content is greyed and shows the banner. */
    private fun sessionVeiled(): Boolean = !SessionState.sessionActive && activeModules().any { it.instance.type !in CLIENT_ONLY_MODULES }

    /** The banner across the top of the content while the session isn't active; its action opens Access. */
    private fun renderSessionBanner(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        bannerActionBounds = null
        val phase = ConnectionStatus.phase(SessionState.handshakeState)
        val onServer = SessionState.serverAddress != null
        val problem = connectionProblem()
        val (title, detail) = ConnectionStatus.banner(phase, onServer, problem) ?: return
        val content = geometry.content
        val margin = 8
        val h = uiFont.lineHeight * 2 + 14
        val b = Bounds(content.x + margin, content.y + margin, content.width - margin * 2, h)
        VenusDraw.shadow(graphics, b, spread = 8, strength = 0.35f, radius = VenusTheme.RADIUS, offsetY = 2)
        VenusDraw.card(graphics, b, VenusTheme.RAISED, VenusTheme.BORDER_BRIGHT, VenusTheme.RADIUS)
        val tint = if (phase == ConnectionPhase.AUTHENTICATING) VenusTheme.WARNING else VenusTheme.TEXT_MUTED
        VenusDraw.pulseDot(graphics, b.x + 12, b.y + 7 + uiFont.lineHeight / 2, tint, Motion.phase(1800f), 2)
        val offline = onServer && phase == ConnectionPhase.OFFLINE
        val review = offline && problem?.reviewKey == true
        val action = review || offline && pageHosting(UiModuleType.AUTH_WORKFLOW) != null
        val actionLabel = if (review) "Review key" else "Open Access"
        val actionW = if (action) uiFont.width(actionLabel) + 20 else 0
        val textW = b.width - 30 - actionW
        VenusDraw.text(graphics, uiFont, uiFont.plainSubstrByWidth(title, textW), b.x + 22, b.y + 7, VenusTheme.TEXT)
        VenusDraw.text(
            graphics,
            uiFont,
            uiFont.plainSubstrByWidth(detail, textW),
            b.x + 22,
            b.y + 7 + uiFont.lineHeight + 1,
            VenusTheme.TEXT_MUTED,
        )
        if (action) {
            val ab = Bounds(b.right - actionW - 8, b.centerY - VenusDimensions.BUTTON_HEIGHT / 2, actionW, VenusDimensions.BUTTON_HEIGHT)
            bannerActionBounds = ab
            val hover = chromeHover.getOrPut("banner") { Animation(VenusDimensions.ANIM_HOVER_MS) }
            hover.target = if (ab.contains(mouseX, mouseY)) 1f else 0f
            hover.tickFrame()
            VenusControls.button(graphics, uiFont, ab, actionLabel, hover.eased())
        }
    }

    private fun renderChromeButton(
        graphics: GuiGraphicsExtractor,
        key: String,
        bounds: Bounds,
        label: String?,
        icon: String?,
        mouseX: Int,
        mouseY: Int,
        danger: Boolean = false,
    ) {
        val hover = chromeHover.getOrPut(key) { Animation(VenusDimensions.ANIM_HOVER_MS) }
        hover.target = if (bounds.contains(mouseX, mouseY)) 1f else 0f
        hover.tickFrame()
        val t = hover.eased()
        val tint = if (danger) VenusTheme.DANGER else VenusTheme.ACCENT
        val radius = if (label == null) bounds.height / 2 else VenusTheme.RADIUS
        VenusDraw.card(
            graphics,
            bounds,
            VenusDraw.blendArgb(VenusDraw.withAlpha(VenusTheme.RAISED, 0.7f), VenusDraw.withAlpha(tint, 0.16f), t),
            VenusDraw.blendColor(VenusTheme.BORDER, VenusDraw.withAlpha(tint, 1f), t * 0.6f),
            radius,
        )
        val color = VenusDraw.blendColor(VenusTheme.TEXT_MUTED, if (danger) VenusTheme.DANGER else VenusTheme.TEXT, t)
        if (label == null && icon != null) {
            VenusIcons.draw(graphics, icon, bounds.centerX - VenusIcons.SIZE / 2, bounds.centerY - VenusIcons.SIZE / 2, color)
            return
        }
        val text = label ?: return
        val iconW = if (icon != null) VenusIcons.SIZE + 4 else 0
        val total = iconW + uiFont.width(text)
        val startX = bounds.centerX - total / 2
        if (icon != null) VenusIcons.draw(graphics, icon, startX, bounds.centerY - VenusIcons.SIZE / 2, color)
        VenusDraw.text(graphics, uiFont, text, startX + iconW, bounds.centerY - uiFont.lineHeight / 2 + 1, color)
    }

    private fun renderNavigation(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val nav = geometry.navigation
        val vertical = shell.navigationPlacement.isVertical()
        VenusDraw.rect(graphics, nav, VenusDraw.withAlpha(VenusTheme.SIDEBAR, 0.55f))
        when (shell.navigationPlacement) {
            NavigationPlacement.LEFT -> VenusDraw.vSeparator(graphics, nav.right - 1, nav.y + 6, nav.height - 12, VenusTheme.BORDER)
            NavigationPlacement.RIGHT -> VenusDraw.vSeparator(graphics, nav.x, nav.y + 6, nav.height - 12, VenusTheme.BORDER)
            NavigationPlacement.TOP ->
                VenusDraw.fadedSeparator(
                    graphics,
                    nav.x + 8,
                    nav.bottom - 1,
                    nav.width - 16,
                    VenusTheme.BORDER_BRIGHT,
                )
            NavigationPlacement.BOTTOM -> VenusDraw.fadedSeparator(graphics, nav.x + 8, nav.y, nav.width - 16, VenusTheme.BORDER_BRIGHT)
        }

        val pages = visiblePages()
        renderNavigationHeadings(graphics, pages, vertical)
        val activeIndex = pages.indexOfFirst { it.id == activePageId }
        // Sliding highlight that glides between items.
        navHighlight.target = navigationTargetPosition()
        navHighlight.tick()
        val highlight = navHighlight.value
        if (activeIndex >= 0) {
            val anchor = navigationItemBounds(activeIndex)
            // The highlight springs between items at sub-pixel positions.
            val pos = highlight
            val hx = if (vertical) anchor.x.toFloat() else pos
            val hy = if (vertical) pos else anchor.y.toFloat()
            val hw = anchor.width.toFloat()
            val hh = anchor.height.toFloat()
            VenusDraw.box(
                graphics,
                hx,
                hy,
                hw,
                hh,
                VenusTheme.RADIUS.toFloat(),
                VenusDraw.withAlpha(VenusTheme.ACTIVE, 0.9f),
                VenusDraw.withAlpha(VenusTheme.ACTIVE, 0.7f),
                VenusTheme.BORDER_BRIGHT,
            )
            if (vertical) {
                val barH = (hh - 10f).coerceAtLeast(4f)
                VenusDraw.box(graphics, hx + 1f, hy + 5f, 2f, barH, 1f, VenusTheme.ACCENT, VenusTheme.ACCENT_2)
            } else {
                val barW = (hw / 3f).coerceAtLeast(8f)
                VenusDraw.box(
                    graphics,
                    hx + (hw - barW) / 2f,
                    hy + hh - 2f,
                    barW,
                    2f,
                    1f,
                    VenusTheme.ACCENT,
                    VenusTheme.ACCENT_2,
                    horizontal = true,
                )
            }
        }

        pages.forEachIndexed { index, page ->
            val bounds = navigationItemBounds(index)
            val active = index == activeIndex
            // How far the sliding highlight covers this item (0..1), so its colours change as the highlight
            // arrives instead of jumping ahead of it.
            val covered =
                if (activeIndex < 0) {
                    0f
                } else if (vertical) {
                    (1f - abs(highlight - bounds.y) / bounds.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                } else {
                    (1f - abs(highlight - bounds.x) / bounds.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                }
            val hover = navHover.getOrPut(page.id) { Animation(VenusDimensions.ANIM_HOVER_MS) }
            hover.target = if (bounds.contains(mouseX, mouseY) && !active) 1f else 0f
            hover.tickFrame()
            val h = hover.eased()
            if (h > 0f) VenusDraw.roundRect(graphics, bounds, VenusDraw.withAlpha(VenusTheme.HOVER, 0.85f * h))

            val idle = VenusDraw.blendColor(VenusTheme.TEXT_MUTED, VenusTheme.TEXT, h)
            val textColor = VenusDraw.blendColor(idle, VenusTheme.TEXT, covered)
            val iconY = bounds.centerY - VenusIcons.SIZE / 2
            val textY = bounds.centerY - uiFont.lineHeight / 2 + 1
            if (shell.showNavigationLabels) {
                if (vertical) {
                    // The hovered item's icon and label glide right by up to 2 units, at sub-pixel steps so the
                    // motion stays smooth instead of jumping a whole pixel at a time.
                    val pose = UiRuntime.pose(graphics)
                    pose.pushMatrix()
                    pose.translate(h * 2f, 0f)
                    VenusIcons.draw(graphics, page.icon, bounds.x + 10, iconY, textColor)
                    VenusDraw.textTruncated(graphics, uiFont, page.title, bounds.x + 25, textY, bounds.width - 32, textColor)
                    pose.popMatrix()
                } else {
                    val total = VenusIcons.SIZE + 5 + uiFont.width(page.title)
                    if (navigationLabelled(index)) {
                        val sx = bounds.centerX - total / 2
                        VenusIcons.draw(graphics, page.icon, sx, iconY, textColor)
                        VenusDraw.text(graphics, uiFont, page.title, sx + VenusIcons.SIZE + 5, textY, textColor)
                    } else {
                        VenusIcons.draw(graphics, page.icon, bounds.centerX - VenusIcons.SIZE / 2, iconY, textColor)
                    }
                }
            } else {
                VenusIcons.draw(graphics, page.icon, bounds.centerX - VenusIcons.SIZE / 2, iconY, textColor)
            }
            needFor(page.id)?.let { renderNeedDot(graphics, bounds, vertical, it) }
        }
    }

    /** Group labels over the side navigation's groups, or thin dividers between them when space is short. */
    private fun renderNavigationHeadings(
        graphics: GuiGraphicsExtractor,
        pages: List<UiPageDefinition>,
        vertical: Boolean,
    ) {
        val nav = geometry.navigation
        if (vertical) {
            for (heading in verticalNavigation(pages).headings) {
                if (heading.text.isEmpty() || !shell.showNavigationLabels) {
                    VenusDraw.rect(graphics, nav.x + 14, heading.y, nav.width - 28, 1, VenusDraw.withAlpha(VenusTheme.BORDER, 0.8f))
                } else {
                    VenusDraw.eyebrow(graphics, uiFont, heading.text, nav.x + 14, heading.y + 4, VenusTheme.TEXT_DISABLED)
                }
            }
        } else {
            pages.zipWithNext().forEachIndexed { index, (a, b) ->
                if (NavigationGroups.groupOf(a.id) == NavigationGroups.groupOf(b.id)) return@forEachIndexed
                val right = navigationItemBounds(index).right
                VenusDraw.rect(graphics, right + 2, nav.y + 8, 1, nav.height - 16, VenusTheme.BORDER)
            }
        }
    }

    private fun visiblePages(): List<UiPageDefinition> =
        NavigationGroups
            .arrange(profile.pages.filter { it.visible }, UiPageDefinition::id, UiPageDefinition::order)
            .map(::liveTitle)

    /**
     * The factory Plugins page reads "Mods" while connected to a Fabric server, and the client's own
     * settings page reads "Venus" with a gear, also in profiles saved before it was renamed.
     */
    private fun liveTitle(page: UiPageDefinition): UiPageDefinition =
        if (page.id == FactoryUiProfile.ADDONS_PAGE_ID && page.title == "Plugins" && AddonState.info?.kind == "mod") {
            page.copy(title = "Mods")
        } else if (page.id == NavigationGroups.PINNED_PAGE_ID && page.title == "Settings") {
            page.copy(title = "Venus", icon = "gear")
        } else {
            page
        }

    /** The side navigation's layout for [pages], cached until the pages or the panel change. */
    private fun verticalNavigation(pages: List<UiPageDefinition>): NavigationGroups.Vertical {
        val nav = geometry.navigation
        val top = nav.y + geometry.navigationLead + NAV_TOP
        val key = Triple(pages.map { it.id }, top, nav.bottom)
        navLayoutCache?.let { (cachedKey, layout) -> if (cachedKey == key) return layout }
        val labelHeight = if (shell.showNavigationLabels) uiFont.lineHeight + 7 else NavigationGroups.DIVIDER
        val layout =
            NavigationGroups.vertical(
                pages.map { NavigationGroups.groupOf(it.id) },
                top,
                nav.bottom - 6,
                labelHeight,
                NAV_STEP,
                MIN_NAV_STEP,
            )
        navLayoutCache = key to layout
        return layout
    }

    private fun NavigationPlacement.isVertical(): Boolean = this == NavigationPlacement.LEFT || this == NavigationPlacement.RIGHT

    private fun navigationTargetPosition(): Float {
        val index = visiblePages().indexOfFirst { it.id == activePageId }.coerceAtLeast(0)
        val bounds = navigationItemBounds(index)
        return if (shell.navigationPlacement.isVertical()) bounds.y.toFloat() else bounds.x.toFloat()
    }

    private fun navigationItemBounds(index: Int): Bounds {
        val pages = visiblePages()
        return if (shell.navigationPlacement.isVertical()) {
            val layout = verticalNavigation(pages)
            val y = layout.itemY.getOrElse(index) { layout.itemY.lastOrNull() ?: geometry.navigation.y }
            Bounds(geometry.navigation.x + 8, y, geometry.navigation.width - 16, layout.itemHeight)
        } else {
            // Groups are split by a small gap that holds a divider line.
            val inner = geometry.navigation.inset(8, 0)
            val breaks = pages.zipWithNext().map { (a, b) -> NavigationGroups.groupOf(a.id) != NavigationGroups.groupOf(b.id) }
            val itemWidth = (inner.width - breaks.count { it } * GROUP_GAP) / pages.size.coerceAtLeast(1)
            val x = inner.x + index * itemWidth + breaks.take(index).count { it } * GROUP_GAP
            Bounds(x + 2, geometry.navigation.y + 4, itemWidth - 4, geometry.navigation.height - 8)
        }
    }

    private fun chromeButtonY(): Int = geometry.chrome.y + (geometry.chrome.height - CHROME_SIZE) / 2

    private fun resetBounds(): Bounds = Bounds(geometry.chrome.right - RESET_OFFSET, chromeButtonY(), 78, CHROME_SIZE)

    private fun closeBounds(): Bounds = Bounds(geometry.chrome.right - CLOSE_OFFSET, chromeButtonY(), CHROME_SIZE, CHROME_SIZE)

    // ------------------------------------------------------------------
    // Input
    // ------------------------------------------------------------------

    override fun mouseClicked(
        event: MouseButtonEvent,
        doubleClick: Boolean,
    ): Boolean {
        val mouseX = event.x().toInt()
        val mouseY = event.y().toInt()
        val button = event.button()
        if (modal != null) return if (button == InputConstants.MOUSE_BUTTON_LEFT) handleModalClick(mouseX, mouseY) else true
        if (popup != null) return if (button == InputConstants.MOUSE_BUTTON_LEFT) handlePopupClick(mouseX, mouseY) else true
        if (quickJump != null) return clickQuickJump(mouseX, mouseY, button)
        openMenuPage()?.let {
            // An open dropdown menu takes the click; one that misses the menu only closes it.
            if (!it.mouseClicked(event.x(), event.y(), button)) it.closeMenu()
            return true
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT) {
            if (clickToast(mouseX, mouseY)) return true
            pathParts.firstOrNull { it.first.contains(mouseX, mouseY) }?.let {
                goBack(it.second)
                return true
            }
            if (safeMode && resetBounds().contains(mouseX, mouseY)) {
                // Safe mode must always reach the factory profile, even if persisting the choice fails.
                runCatching { services.profiles.activate(UiProfilesFile.FACTORY_PROFILE_ID) }
                minecraft.gui.setScreen(ModularVenusScreen(services, FactoryUiProfile.profile))
                return true
            }
            if (closeBounds().contains(mouseX, mouseY)) {
                onClose()
                return true
            }
            if (connectionBounds?.contains(mouseX, mouseY) == true) {
                dashboardPage()?.let(::navigate)
                return true
            }
            if (bannerActionBounds?.contains(mouseX, mouseY) == true) {
                if (connectionProblem()?.reviewKey == true) {
                    SessionState.reviewTrust()
                } else {
                    pageHosting(UiModuleType.AUTH_WORKFLOW)?.let(::navigate)
                }
                return true
            }
            visiblePages().forEachIndexed { index, page ->
                if (navigationItemBounds(index).contains(mouseX, mouseY)) {
                    // The click is the answer: no tip over the page until the pointer leaves this item.
                    navTipIndex = index
                    navTipSince = Long.MAX_VALUE
                    navigate(page.id)
                    return true
                }
            }
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && gripBounds().contains(mouseX, mouseY)) {
            if (doubleClick) resetSize() else resizing = true
            return true
        }
        if (visibleModules().any { it.mouseClicked(event.x(), event.y(), button) }) return true
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseDragged(
        event: MouseButtonEvent,
        dragX: Double,
        dragY: Double,
    ): Boolean {
        if (resizing) {
            resizeTo(event.x().toInt(), event.y().toInt())
            return true
        }
        if (modal == null && popup == null && pageModules().any { it.mouseDragged(event.x(), event.y()) }) return true
        return super.mouseDragged(event, dragX, dragY)
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        quickJump?.let { jump ->
            val ch = event.codepoint()
            if (Character.isValidCodePoint(ch) && !Character.isISOControl(ch)) jump.type(String(Character.toChars(ch)))
            return true
        }
        val request = modal
        if (request != null) {
            val ch = event.codepoint()
            if (request.requiredText != null &&
                Character.isValidCodePoint(ch) &&
                !Character.isISOControl(ch) &&
                modalTyped.length < MAX_TYPED
            ) {
                modalTyped += String(Character.toChars(ch))
            }
            return true
        }
        if (modal == null && popup == null && pageModules().any { it.charTyped(event.codepoint()) }) return true
        return super.charTyped(event)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (resizing) {
            resizing = false
            val dragged = widthShare != profile.shell.widthPercent || heightShare != profile.shell.heightPercent
            remember { it.copy(width = widthShare.takeIf { dragged }, height = heightShare.takeIf { dragged }) }
            return true
        }
        if (modal == null && popup == null && visibleModules().any { it.mouseReleased(event.x(), event.y(), event.button()) }) return true
        return super.mouseReleased(event)
    }

    /** Files dragged onto the window from the desktop: the Files page uploads them; folders are skipped. */
    override fun onFilesDrop(paths: List<Path>) {
        if (modal != null || popup != null) return
        val files = paths.filter { Files.isRegularFile(it) }.map { it.toAbsolutePath().toString() }
        val skipped = paths.size - files.size
        val taken = files.isNotEmpty() && pageModules().any { it.page.filesDropped(files) }
        when {
            !taken && pageModules().none { it.page is ComposeFilesPage } ->
                showToast("Drop files on the Files page to upload them to the server.", ToastKind.INFO, "Open Files to upload")
            skipped > 0 ->
                showToast("Only files can be uploaded; drop the files inside a folder instead.", ToastKind.WARN, "Folders skipped")
        }
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double,
    ): Boolean {
        if (popup != null) return true
        if (visibleModules().any { it.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount) }) return true
        if (!geometry.content.contains(mouseX, mouseY)) return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
        val maxScroll = maxPageScroll()
        if (maxScroll == 0) return false
        val current = pageScroll[activePageId] ?: 0
        pageScroll[activePageId] = (current - (verticalAmount * profile.theme.rowHeight).toInt()).coerceIn(0, maxScroll)
        layoutActiveModules()
        return true
    }

    /** How far the active page scrolls. */
    private fun maxPageScroll(): Int = (pageContentHeight - geometry.content.height + profile.theme.contentPadding * 2).coerceAtLeast(0)

    override fun keyPressed(event: KeyEvent): Boolean {
        if (PanelKeybind.matchesRecovery(event)) {
            minecraft.gui.setScreen(ModularVenusScreen(services, FactoryUiProfile.profile, safeMode = true))
            return true
        }
        val typing = quickJump != null || focused is net.minecraft.client.gui.components.EditBox || codeEditorFocused()
        if (PanelKeybind.matches(event, typing)) {
            onClose()
            return true
        }
        quickJump?.let {
            quickJumpKey(it, event)
            return true
        }
        if (modal == null && popup == null) {
            openMenuPage()?.let {
                it.menuKey(event.key())
                return true
            }
        }
        if (event.key() == InputConstants.KEY_ESCAPE) {
            if (modal != null) {
                finishModal(false)
            } else if (popup != null) {
                closePopup()
            } else if (playersPage?.dismissModal() == true) {
                // A dialog on the Players page closed; the panel stays.
            } else if (composeSettingsPages.any(ComposeSettingsOverviewPage::dismissOverlay)) {
                // The font popup on the Settings page closed; the panel stays.
            } else if (blurPageFocus()) {
                // Esc leaves the focused field or control first.
            } else if (pageModules().any { it.page.back() }) {
                // Then goes up a level (a profile, an open item, a folder); only the page's top level closes the panel.
            } else {
                onClose()
            }
            return true
        }
        if (modal != null) return modalKey(event.key()) || true
        if (popup != null) return true
        if (event.key() == InputConstants.KEY_K && event.modifiers() and InputConstants.MOD_CONTROL != 0) {
            openQuickJump()
            return true
        }
        if (pageShortcut(event)) return true
        pageModules().forEach {
            if (it.keyPressed(event.key(), 0, event.modifiers())) return true
        }
        if (!typing && activeModules().filterIsInstance<ServerStatusModule>().any { it.keyPressed(event.key()) }) return true
        if (focusKey(event)) return true
        return super.keyPressed(event)
    }

    /** Ctrl+1…9 jump to the sidebar's items; Ctrl+Tab and Ctrl+Shift+Tab step to the next or previous page. */
    private fun pageShortcut(event: KeyEvent): Boolean {
        if (event.modifiers() and InputConstants.MOD_CONTROL == 0) return false
        val pages = visiblePages()
        if (pages.isEmpty()) return false
        val digit = PAGE_KEYS.indexOf(event.key())
        if (digit >= 0) {
            pages.getOrNull(digit)?.let { navigate(it.id) }
            return true
        }
        if (event.key() != InputConstants.KEY_TAB) return false
        val current = pages.indexOfFirst { it.id == activePageId }.coerceAtLeast(0)
        val step = if (event.modifiers() and InputConstants.MOD_SHIFT != 0) -1 else 1
        navigate(pages[(current + step + pages.size) % pages.size].id)
        return true
    }

    /** Tab and Shift+Tab move through the page's controls; Enter and Space press the focused one. */
    private fun focusKey(event: KeyEvent): Boolean {
        val pages = pageModules().mapNotNull { it.page.compose }
        if (pages.isEmpty()) return false
        val key = event.key()
        if (key == InputConstants.KEY_TAB) {
            val backwards = event.modifiers() and InputConstants.MOD_SHIFT != 0
            if (pages.any { it.cycleFocus(backwards) }) {
                // The screen's own focus follows: a native box the page focused, or none.
                setFocused(children().firstOrNull { it is net.minecraft.client.gui.components.EditBox && it.isFocused })
                return true
            }
            return false
        }
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER || key == InputConstants.KEY_SPACE) {
            return pages.any { it.activateFocused() }
        }
        // Ctrl shortcuts (Ctrl+S saves) reach every page, also those that take no other keys.
        if (event.modifiers() and InputConstants.MOD_CONTROL != 0) {
            return pages.any { it.keyPressed(key, 0, event.modifiers()) }
        }
        return false
    }

    /** Takes focus off the active page's field or control. True when one had it. */
    private fun blurPageFocus(): Boolean {
        val field = focused as? net.minecraft.client.gui.components.EditBox
        // A box hidden by a tab switch has already lost its focus and must not take an Esc.
        val hadScreenField = field?.isFocused == true
        val hadPage = pageModules().mapNotNull { it.page.compose }.map { it.blurFocus() }.any { it }
        if (field != null) setFocused(null)
        return hadScreenField || hadPage
    }

    /** The page with an open dropdown menu, which takes clicks and keys before anything else. */
    private fun openMenuPage(): ComposePage? = pageModules().mapNotNull { it.page.compose }.firstOrNull { it.menuOpen }

    private fun pageModules(): List<PageWorkflowModule> = activeModules().filterIsInstance<PageWorkflowModule>()

    /** Whether the Files page's code editor holds keyboard focus, so the panel hotkey must not steal typing. */
    private fun codeEditorFocused(): Boolean = composeFilesPages.any { it.editorFocused() }

    private fun navigate(pageId: String) {
        if (pageId == activePageId) return
        val pages = visiblePages()
        val from = pages.indexOfFirst { it.id == activePageId }
        val to = pages.indexOfFirst { it.id == pageId }
        pageDirection = if (from >= 0 && to >= 0 && to < from) -1f else 1f
        deactivateCurrentPage()
        activePageId = pageId
        layoutActiveModules()
        activateCurrentPage()
        pageAnim.setImmediate(0f)
        pageAnim.target = 1f
        remember { it.copy(page = pageId) }
    }

    // ------------------------------------------------------------------
    // Path, sidebar dots and quick jump
    // ------------------------------------------------------------------

    /**
     * The page's title and, a level or more deep, the way back to it: "Players / Alice". Every part but the
     * last goes back to its level when clicked. Returns where the path ends.
     */
    private fun renderPath(
        graphics: GuiGraphicsExtractor,
        title: String,
        startX: Int,
        textY: Int,
        mouseX: Int,
        mouseY: Int,
    ): Int {
        val trail = pageModules().flatMap { it.page.trail() }
        val parts = listOf(title) + trail
        val limit = (if (safeMode) resetBounds() else closeBounds()).x - PATH_RESERVE
        var x = startX
        parts.forEachIndexed { index, part ->
            if (index > 0) {
                VenusDraw.text(graphics, uiFont, "/", x + 6, textY, VenusTheme.TEXT_DISABLED)
                x += 16
            }
            val levels = parts.lastIndex - index
            val room = (limit - x).coerceAtLeast(uiFont.width("..."))
            val hit = Bounds(x - 2, textY - 3, uiFont.width(part).coerceAtMost(room) + 4, uiFont.lineHeight + 4)
            val hover = levels > 0 && hit.contains(mouseX, mouseY)
            val color = if (hover || (levels == 0 && trail.isNotEmpty())) VenusTheme.TEXT else VenusTheme.TEXT_MUTED
            val drawn = VenusDraw.textTruncated(graphics, uiFont, part, x, textY, room, color)
            if (hover) {
                VenusDraw.rect(
                    graphics,
                    x,
                    textY + uiFont.lineHeight - 1,
                    uiFont.width(drawn),
                    1,
                    VenusDraw.withAlpha(VenusTheme.TEXT, 0.5f),
                )
            }
            if (levels > 0) pathParts += hit to levels
            x += uiFont.width(drawn)
        }
        return x
    }

    /** Goes back [levels] levels on the open page, as a click on the path does. */
    private fun goBack(levels: Int) {
        repeat(levels) { if (pageModules().none { it.page.back() }) return }
    }

    private fun pageTypes(pageId: String): List<UiModuleType> {
        val layout = if (compact) profile.compactLayout else profile.normalLayout
        return layout.placements.filter { it.pageId == pageId && it.visible }.mapNotNull { modules[it.moduleId]?.instance?.type }
    }

    /** What on [pageId] needs the player and hasn't been seen yet; nothing for the open page. */
    private fun needFor(pageId: String): PageAttention.Need? {
        if (pageId == activePageId) return null
        return pageTypes(pageId).firstNotNullOfOrNull { type -> PageAttention.of(type)?.takeIf { it.key !in seenNeeds } }
    }

    /** Asks once a session for who waits to be let in, then toasts the answer to each Approve or Deny. */
    private fun pollAccess() {
        val supported = SessionState.sessionActive && SessionState.serverProtocol.supports(VenusProtocol.ACCESS_REQUESTS)
        if (supported && !AccessState.asked) services.access.request()
        val result = AccessState.result ?: return
        if (result.requestId != accessRequest) return
        accessRequest = null
        showToast(
            result.message,
            if (result.success) ToastKind.SUCCESS else ToastKind.DANGER,
            if (result.success) "Done" else "Couldn't do that",
        )
    }

    /** Asks once a session how backups stand, so a waiting or finished restore gets its sidebar dot. */
    private fun pollRestore() {
        val supported = SessionState.sessionActive && SessionState.serverProtocol.supports(VenusProtocol.BACKUP_RESTORE)
        if (supported && BackupState.status.requestId == null) services.backups.requestStatus()
    }

    /** The Approve or Deny waiting for the server's answer. */
    private var accessRequest: String? = null

    /** What the open page shows counts as seen, so its dot stays away until something new comes up. */
    private fun markNeedsSeen() {
        for (type in pageTypes(activePageId)) PageAttention.of(type)?.let { seenNeeds += it.key }
    }

    /** The dot on a sidebar item whose page needs the player: right of the label, or on the icon's corner. */
    private fun renderNeedDot(
        graphics: GuiGraphicsExtractor,
        bounds: Bounds,
        vertical: Boolean,
        need: PageAttention.Need,
    ) {
        val color = if (need.danger) VenusTheme.DANGER else VenusTheme.WARNING
        // A failure gets a bigger dot with a "!" cut out, so it reads apart from "needs you" without colour.
        val size = if (need.danger) DANGER_DOT else NEED_DOT
        val x = if (vertical && shell.showNavigationLabels) bounds.right - 10 - (size - NEED_DOT) / 2 else bounds.right - size - 3
        val y = if (vertical && shell.showNavigationLabels) bounds.centerY - size / 2 else bounds.y + 3
        VenusDraw.statusDot(graphics, x, y, color, size)
        if (need.danger) {
            val cx = x + size / 2
            VenusDraw.rect(graphics, cx, y + 2, 1, 3, VenusTheme.ON_ACCENT)
            VenusDraw.rect(graphics, cx, y + 6, 1, 1, VenusTheme.ON_ACCENT)
        }
    }

    private fun openQuickJump() {
        blurPageFocus()
        quickJump = QuickJump(quickJumpEntries())
        quickJumpMouse = -1 to -1
    }

    /** Pages, then online players, then what the pages and the panel offer to do. */
    private fun quickJumpEntries(): List<QuickJump.Entry> =
        buildList {
            val pages = visiblePages()
            pages.forEach { page -> add(QuickJump.Entry(page.title, "Page") { navigate(page.id) }) }
            if (pageHosting(UiModuleType.PLAYERS_WORKFLOW) != null) {
                SessionState.latestPlayerList?.onlinePlayers.orEmpty().forEach { player ->
                    add(QuickJump.Entry(player.displayName, "Player") { openPlayers(player.uuid) })
                }
            }
            val layout = if (compact) profile.compactLayout else profile.normalLayout
            for (placement in layout.placements) {
                if (!placement.visible || pages.none { it.id == placement.pageId }) continue
                val page = (modules[placement.moduleId] as? PageWorkflowModule)?.page ?: continue
                for (action in page.quickActions()) {
                    add(
                        QuickJump.Entry(action.label, "Action") {
                            navigate(placement.pageId)
                            action.run()
                        },
                    )
                }
            }
            if (!safeMode) add(QuickJump.Entry("Edit layout", "Action", ::openEditor))
            add(QuickJump.Entry("Font settings", "Action", ::openFontSettings))
            if (widthShare != profile.shell.widthPercent || heightShare != profile.shell.heightPercent) {
                add(QuickJump.Entry("Reset panel size", "Action", ::resetSize))
            }
        }

    /** Closes the quick jump and does what [entry] does. */
    private fun runQuickJump(entry: QuickJump.Entry? = quickJump?.chosen()) {
        quickJump = null
        entry?.run?.invoke()
    }

    /** Keys while the quick jump is open: arrows or Tab pick, Enter goes, Backspace edits, Esc closes it. */
    private fun quickJumpKey(
        jump: QuickJump,
        event: KeyEvent,
    ) {
        when (event.key()) {
            InputConstants.KEY_ESCAPE -> quickJump = null
            InputConstants.KEY_UP -> jump.move(-1)
            InputConstants.KEY_DOWN -> jump.move(1)
            InputConstants.KEY_TAB -> jump.move(if (event.modifiers() and InputConstants.MOD_SHIFT != 0) -1 else 1)
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> runQuickJump()
            InputConstants.KEY_BACKSPACE -> jump.backspace()
        }
    }

    private fun quickJumpBounds(jump: QuickJump): Bounds {
        val window = geometry.window
        val w = (window.width - 40).coerceIn(QUICK_JUMP_MIN_W, QUICK_JUMP_W)
        val h = QUICK_JUMP_INPUT + jump.matches.size.coerceAtLeast(1) * QUICK_JUMP_ROW + 8
        return Bounds(window.centerX - w / 2, window.y + window.height / 6, w, h)
    }

    private fun quickJumpRow(
        box: Bounds,
        index: Int,
    ): Bounds = Bounds(box.x + 4, box.y + QUICK_JUMP_INPUT + 4 + index * QUICK_JUMP_ROW, box.width - 8, QUICK_JUMP_ROW)

    /** A click on a line goes there; one outside the box closes it. */
    private fun clickQuickJump(
        mouseX: Int,
        mouseY: Int,
        button: Int,
    ): Boolean {
        val jump = quickJump ?: return false
        val box = quickJumpBounds(jump)
        if (!box.contains(mouseX, mouseY)) {
            quickJump = null
            return true
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return true
        jump.matches.indices
            .firstOrNull { quickJumpRow(box, it).contains(mouseX, mouseY) }
            ?.let { runQuickJump(jump.matches[it]) }
        return true
    }

    private fun renderQuickJump(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val jump = quickJump ?: return
        VenusDraw.rect(graphics, 0, 0, width, height, VenusDraw.withAlpha(VenusTheme.MODAL_SCRIM, 0.6f))
        val box = quickJumpBounds(jump)
        VenusDraw.shadow(graphics, box, spread = 12, strength = 0.5f, radius = VenusTheme.RADIUS, offsetY = 4)
        VenusDraw.card(graphics, box, VenusTheme.RAISED, VenusTheme.BORDER_BRIGHT, VenusTheme.RADIUS)
        val inputY = box.y + (QUICK_JUMP_INPUT - uiFont.lineHeight) / 2 + 1
        val textX = box.x + 10
        val room = box.width - 24
        if (jump.query.isEmpty()) {
            VenusDraw.textTruncated(graphics, uiFont, "Jump to a page, player or action", textX, inputY, room, VenusTheme.TEXT_DISABLED)
        } else {
            VenusDraw.textTruncated(graphics, uiFont, jump.query, textX, inputY, room, VenusTheme.TEXT)
        }
        if (Motion.timeMs / CARET_BLINK_MS % 2 == 0L) {
            VenusDraw.rect(
                graphics,
                textX + uiFont.width(jump.query).coerceAtMost(room),
                inputY - 1,
                1,
                uiFont.lineHeight,
                VenusTheme.ACCENT,
            )
        }
        VenusDraw.rect(graphics, box.x + 6, box.y + QUICK_JUMP_INPUT, box.width - 12, 1, VenusTheme.BORDER)
        if ((mouseX to mouseY) != quickJumpMouse) {
            quickJumpMouse = mouseX to mouseY
            jump.matches.indices
                .firstOrNull { quickJumpRow(box, it).contains(mouseX, mouseY) }
                ?.let(jump::pick)
        }
        if (jump.matches.isEmpty()) {
            val row = quickJumpRow(box, 0)
            VenusDraw.text(graphics, uiFont, "Nothing matches", row.x + 6, row.centerY - uiFont.lineHeight / 2 + 1, VenusTheme.TEXT_MUTED)
        }
        jump.matches.forEachIndexed { index, entry ->
            val row = quickJumpRow(box, index)
            val picked = index == jump.selected
            if (picked) VenusDraw.roundRect(graphics, row, VenusTheme.ACTIVE)
            val y = row.centerY - uiFont.lineHeight / 2 + 1
            val kindW = uiFont.width(entry.kind)
            VenusDraw.text(graphics, uiFont, entry.kind, row.right - 6 - kindW, y, VenusTheme.TEXT_DISABLED)
            val color = if (picked) VenusTheme.TEXT else VenusTheme.TEXT_MUTED
            VenusDraw.textTruncated(graphics, uiFont, entry.label, row.x + 6, y, row.width - kindW - 18, color)
        }
    }

    private fun openEditor() {
        // Saving or cancelling in the editor comes back to this page rather than the first one.
        pageAfterEditor = activePageId
        services.openEditor(profile)
    }

    // ------------------------------------------------------------------
    // Modal & toast
    // ------------------------------------------------------------------

    private fun showConfirm(
        title: String,
        message: String,
        action: () -> Unit,
        kind: ModalKind,
    ) {
        if (!profile.behavior.confirmDangerousActions) {
            action()
            return
        }
        val label = ConfirmText.label(title) { uiFont.width(it) <= MAX_CONFIRM_LABEL }
        val required = if (kind == ModalKind.IRREVERSIBLE) ConfirmText.required(title) else null
        openModal(VenusModalRequest(kind, title, message, confirmLabel = label, onConfirm = action, requiredText = required))
    }

    /**
     * Opens the trust dialog when a server key waits for the player's decision, and closes it when
     * the decision went away on its own (the player left the server).
     */
    private fun syncTrustDialog() {
        val pending = SessionState.pendingTrust
        if (pending == null) {
            if (trustModal != null && modal === trustModal) modal = null
            trustModal = null
            shownTrust = null
            return
        }
        if (pending === shownTrust || modal != null) return
        shownTrust = pending
        val request = trustRequest(pending)
        trustModal = request
        openModal(request)
    }

    private fun trustRequest(pending: SessionState.PendingTrust): VenusModalRequest {
        val previous = pending.previousFingerprint
        return if (previous == null) {
            VenusModalRequest(
                kind = ModalKind.CONFIRM,
                title = "Trust ${pending.server}?",
                message =
                    "Venus hasn't met this server before. Trusting it means this panel only talks to a server " +
                        "holding this key. To be sure, run \"venus key\" in the server console and compare.",
                confirmLabel = "Trust",
                cancelLabel = "Not now",
                onConfirm = pending.accept,
                onCancel = pending.decline,
                dismissOnOutsideClick = false,
                fingerprints = listOf("This server's key" to pending.fingerprint),
            )
        } else {
            VenusModalRequest(
                kind = ModalKind.DANGER,
                title = "This server's key has changed",
                message =
                    "Someone may be pretending to be ${pending.server}, or its owner reinstalled Venus. Compare the " +
                        "new key with \"venus key\" in the server console, then type trust to replace the old one.",
                confirmLabel = "Replace key",
                cancelLabel = "Keep old key",
                onConfirm = pending.accept,
                onCancel = pending.decline,
                dismissOnOutsideClick = false,
                requiredText = TRUST_WORD,
                fingerprints = listOf("Trusted before" to previous, "Now" to pending.fingerprint),
            )
        }
    }

    /** Opens [request] with Cancel focused and nothing typed. */
    private fun openModal(request: VenusModalRequest) {
        modal = request
        modalTyped = ""
        modalFocus = VenusModal.FOCUS_CANCEL
        modalAnim.setImmediate(0f)
        modalAnim.target = 1f
    }

    /** Closes the dialog through [confirm] or cancel; a confirm that still waits for its typed text does nothing. */
    private fun finishModal(confirm: Boolean) {
        val request = modal ?: return
        if (confirm) {
            if (!VenusModal(modalBounds(), request).confirmEnabled(modalTyped)) return
            modal = null
            request.onConfirm()
        } else {
            modal = null
            request.onCancel()
        }
    }

    /** Keys while a dialog is open: Tab moves focus, Enter presses the focused button, Backspace edits the typed text. */
    private fun modalKey(key: Int): Boolean {
        val request = modal ?: return false
        when (key) {
            InputConstants.KEY_TAB -> modalFocus = 1 - modalFocus
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> finishModal(modalFocus == VenusModal.FOCUS_CONFIRM)
            InputConstants.KEY_BACKSPACE -> if (request.requiredText != null) modalTyped = modalTyped.dropLast(1)
            else -> return false
        }
        return true
    }

    private fun renderModal(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val request = modal ?: return
        val fade = modalAnim.eased(Ease::outCubic)
        VenusDraw.rect(graphics, 0, 0, width, height, VenusDraw.withAlpha(VenusTheme.MODAL_SCRIM, fade))
        val bounds = modalBounds()
        val pop = 0.92f + 0.08f * modalAnim.eased(Ease::standard)
        val pose = UiRuntime.pose(graphics)
        pose.pushMatrix()
        pose.translate(bounds.centerX.toFloat(), bounds.centerY.toFloat() + (1f - fade) * 6f)
        pose.scale(pop, pop)
        pose.translate(-bounds.centerX.toFloat(), -bounds.centerY.toFloat())
        VenusModal(bounds, request).render(graphics, uiFont, mouseX, mouseY, modalTyped, modalFocus)
        pose.popMatrix()
    }

    private fun handleModalClick(
        mouseX: Int,
        mouseY: Int,
    ): Boolean {
        val request = modal ?: return false
        val component = VenusModal(modalBounds(), request)
        when {
            component.confirmBounds(uiFont).contains(mouseX, mouseY) -> finishModal(true)
            component.cancelBounds(uiFont).contains(mouseX, mouseY) -> finishModal(false)
            !modalBounds().contains(mouseX, mouseY) && request.dismissOnOutsideClick -> finishModal(false)
        }
        return true
    }

    private fun modalBounds(): Bounds {
        val h = modal?.let { VenusModal.heightFor(uiFont, it, MODAL_WIDTH) } ?: MODAL_HEIGHT
        return Bounds(width / 2 - MODAL_WIDTH / 2, height / 2 - h / 2, MODAL_WIDTH, h)
    }

    // ------------------------------------------------------------------
    // Popups: metric history and font settings
    // ------------------------------------------------------------------

    /**
     * A clickable metric card: the Players count opens the Players page, the health cards open the
     * Profiler, or their history popup when no page hosts the Profiler.
     */
    private fun onCardAction(card: UiModuleInstance) {
        when (MetricCardModule.actionLabel(card)) {
            MetricCardModule.PLAYERS -> openPlayers(null)
            MetricCardModule.PROFILER -> pageHosting(UiModuleType.PROFILER_WORKFLOW)?.let(::navigate) ?: openHistory(card)
        }
    }

    /** Navigate to whichever page hosts the Players workflow, optionally opening [uuid]'s profile. */
    private fun openPlayers(uuid: String?) {
        val pageId = pageHosting(UiModuleType.PLAYERS_WORKFLOW) ?: return
        navigate(pageId)
        if (uuid != null) playersPage?.selectAndNavigate(uuid)
    }

    private fun reapplyTheme() {
        UiThemeRuntime.activate(profile.theme)
    }

    /** Goes to the page an alert was about. */
    internal fun showAlert(kind: AlertKind) {
        val type =
            when (kind) {
                AlertKind.ACCESS -> UiModuleType.AUTH_WORKFLOW
                AlertKind.BACKUP_FAILED -> UiModuleType.BACKUPS_WORKFLOW
                AlertKind.LOW_TPS -> null
            }
        (type?.let(::pageHosting) ?: dashboardPage())?.let(::navigate)
    }

    private fun openConsole() {
        consoleTabs.tab = ConsoleTab.LIVE
        (
            pageHosting(
                UiModuleType.CONSOLE_WORKFLOW,
            ) ?: pageHosting(UiModuleType.CONSOLE_LOG) ?: pageHosting(UiModuleType.CONSOLE_INPUT)
        )?.let(::navigate)
    }

    /** The page the status pill opens: the one with the server status, else the metric cards, else the first. */
    private fun dashboardPage(): String? =
        pageHosting(UiModuleType.SERVER_STATUS) ?: pageHosting(UiModuleType.METRIC_CARD) ?: visiblePages().firstOrNull()?.id

    private fun pageHosting(type: UiModuleType): String? {
        val layout = if (compact) profile.compactLayout else profile.normalLayout
        return layout.placements.firstOrNull { modules[it.moduleId]?.instance?.type == type && it.visible }?.pageId
    }

    private fun openHistory(card: UiModuleInstance) {
        val view = MetricCardModule.historyView(card) ?: return
        showPopup(MetricHistoryPopup(view.title, view.primary, view.secondary))
    }

    private fun openFontSettings() = showPopup(FontSettingsPopup())

    private fun showPopup(next: VenusPopup) {
        next.layout(popupBounds(next))
        next.open()
        popup = next
        popupAnim.setImmediate(0f)
        popupAnim.target = 1f
    }

    private fun closePopup() {
        popup = null
    }

    /** Centered over the window, leaving a margin so the panel still frames it. */
    private fun popupBounds(popup: VenusPopup): Bounds {
        val window = geometry.window
        val (w, h) = popup.size(window.width - 40, window.height - 40)
        return Bounds(window.centerX - w / 2, window.centerY - h / 2, w, h)
    }

    private fun renderPopup(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val popup = popup ?: return
        val fade = popupAnim.eased(Ease::outCubic)
        VenusDraw.rect(graphics, 0, 0, width, height, VenusDraw.withAlpha(VenusTheme.MODAL_SCRIM, 0.55f * fade))
        val bounds = popup.bounds
        val pop = 0.94f + 0.06f * popupAnim.eased(Ease::standard)
        val pose = UiRuntime.pose(graphics)
        pose.pushMatrix()
        pose.translate(bounds.centerX.toFloat(), bounds.centerY.toFloat() + (1f - fade) * 8f)
        pose.scale(pop, pop)
        pose.translate(-bounds.centerX.toFloat(), -bounds.centerY.toFloat())
        popup.render(graphics, uiFont, mouseX, mouseY, partialTick)
        pose.popMatrix()
    }

    private fun handlePopupClick(
        mouseX: Int,
        mouseY: Int,
    ): Boolean {
        val popup = popup ?: return false
        if (popup.closeBounds().contains(mouseX, mouseY) || !popup.bounds.contains(mouseX, mouseY)) {
            closePopup()
        } else {
            popup.mouseClicked(mouseX, mouseY)
        }
        return true
    }

    private fun showToast(
        message: String,
        kind: ToastKind = ToastKind.INFO,
        title: String? = null,
        action: (() -> Unit)? = null,
        actionLabel: String = ToastStack.RETRY,
    ) {
        toasts.show(kind, title, message, action, actionLabel)
    }

    /**
     * Where each toast showing now sits: the newest at the bottom right, older ones stacked above it, all
     * above the page's action or save bar.
     */
    private fun toastLayout(): List<Pair<ToastStack.Toast, Bounds>> {
        val sized =
            toasts.toasts.asReversed().map { toast ->
                val extra = (toastLines(toast).size - 1) * (uiFont.lineHeight + 1)
                toast to (if (toast.title != null) 40 else 30) + extra
            }
        val x = width - TOAST_WIDTH - TOAST_MARGIN
        var bottom =
            ToastStack.floor(
                height - TOAST_MARGIN,
                x,
                x + TOAST_WIDTH,
                sized.sumOf { it.second + TOAST_GAP },
                TOAST_GAP,
                pageModules().flatMap {
                    it.page.compose
                        ?.keepClear()
                        .orEmpty()
                },
            )
        return sized.map { (toast, h) ->
            val bounds = Bounds(x, bottom - h, TOAST_WIDTH, h)
            bottom -= h + TOAST_GAP
            toast to bounds
        }
    }

    /** How much width a toast's text has, beside its action button or close cross. */
    private fun toastTextWidth(toast: ToastStack.Toast): Int {
        val actionW =
            when {
                toast.action != null -> TOAST_RETRY_W + 8
                toast.sticky -> TOAST_CLOSE_W
                else -> 0
            }
        return TOAST_WIDTH - 26 - actionW
    }

    private fun toastLines(toast: ToastStack.Toast): List<String> = ToastStack.lines(toast.message, toastTextWidth(toast), uiFont::width)

    /** The action button (Retry, Undo) at the right edge of a toast that offers one. */
    private fun retryBounds(toast: Bounds): Bounds = Bounds(toast.right - TOAST_RETRY_W - 6, toast.centerY - 7, TOAST_RETRY_W, 14)

    /** A click on a toast: its action button (Retry, Undo) runs the action, anywhere else dismisses it. */
    private fun clickToast(
        mouseX: Int,
        mouseY: Int,
    ): Boolean {
        val (toast, bounds) = toastLayout().firstOrNull { it.second.contains(mouseX, mouseY) } ?: return false
        if (toast.action != null && retryBounds(bounds).contains(mouseX, mouseY)) toasts.act(toast) else toasts.dismiss(toast)
        return true
    }

    private fun renderToasts(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        toasts.prune()
        for ((toast, bounds) in toastLayout()) renderToast(graphics, toast, bounds, mouseX, mouseY)
    }

    private fun renderToast(
        graphics: GuiGraphicsExtractor,
        current: ToastStack.Toast,
        base: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        val life = toasts.life(current)
        val enterMs = Motion.duration(VenusDimensions.ANIM_TOAST_MS)
        val enter = if (enterMs <= 0f) 1f else Ease.standard(toasts.age(current) / enterMs)
        val exit = if (enterMs <= 0f || life == null) 1f else Ease.standard((life * ToastStack.FADE_MS / enterMs).coerceIn(0f, 1f))
        val presence = minOf(enter, exit)
        val bounds = base.translate(((1f - presence) * (TOAST_WIDTH + 24)).toInt(), 0)
        val color = current.kind.color
        VenusDraw.shadow(graphics, bounds, spread = 10, strength = 0.55f)
        VenusDraw.card(graphics, bounds, VenusTheme.OVERLAY, VenusDraw.withAlpha(color, 0.35f))
        VenusDraw.roundRect(graphics, Bounds(bounds.x + 6, bounds.y + 7, 2, bounds.height - 14), color, 1)
        val textX = bounds.x + 16
        val maxW = toastTextWidth(current)
        val lines = toastLines(current)
        var lineY =
            if (current.title != null) {
                VenusDraw.textTruncated(graphics, uiFont, current.title, textX, bounds.y + 9, maxW, VenusTheme.TEXT)
                bounds.y + 11 + uiFont.lineHeight
            } else {
                bounds.centerY - (lines.size * (uiFont.lineHeight + 1) - 1) / 2 + 1
            }
        val textColor = if (current.title != null) VenusTheme.TEXT_MUTED else VenusTheme.TEXT
        for (line in lines) {
            VenusDraw.textTruncated(graphics, uiFont, line, textX, lineY, maxW, textColor)
            lineY += uiFont.lineHeight + 1
        }
        if (current.action != null) {
            val retry = retryBounds(bounds)
            val fill = if (retry.contains(mouseX, mouseY)) VenusTheme.HOVER else VenusTheme.RAISED
            VenusDraw.card(graphics, retry, fill, VenusDraw.withAlpha(color, 0.5f))
            VenusDraw.textCentered(graphics, uiFont, current.actionLabel, retry, VenusTheme.TEXT)
        } else if (current.sticky) {
            // An error stays until it is clicked away; the cross says so.
            VenusIcons.draw(graphics, "close", bounds.right - 6 - VenusIcons.SIZE, bounds.y + 6, VenusTheme.TEXT_MUTED)
        }
        if (life != null) {
            val barW = ((bounds.width - 16) * life).toInt()
            if (barW > 0) VenusDraw.rect(graphics, bounds.x + 8, bounds.bottom - 3, barW, 1, VenusDraw.withAlpha(color, 0.6f))
        }
    }

    /** Set once the player chose to close with unsaved edits, so the second call goes through. */
    private var discardConfirmed = false

    /** Closing the panel drops unsaved file, rule and block edits, so it asks first, once, while there are some. */
    override fun onClose() {
        val files = composeFilesPages.mapNotNull { it.unsavedPath() }
        val rules = composeEventsPages.mapNotNull { it.unsavedName() }
        val unsaved = files + rules
        if (unsaved.isEmpty() || discardConfirmed) {
            super.onClose()
            return
        }
        val title =
            when {
                unsaved.size > 1 -> "Discard unsaved changes?"
                files.isNotEmpty() -> FilesModel.discardTitle(files.single())
                else -> "Discard changes to ${rules.single()}?"
            }
        showConfirm(
            title,
            "Your changes to ${unsaved.joinToString(" and ")} aren't saved. Closing the panel drops them.",
            {
                discardConfirmed = true
                onClose()
            },
            ModalKind.DANGER,
        )
    }

    override fun removed() {
        deactivateCurrentPage()
        dataRuntime.clear()
        if (UiRuntime.openingLink) {
            away = true
            leftForLink = this
        } else {
            disposePages()
        }
        VenusScale.leave()
        super.removed()
    }

    private fun disposePages() {
        // Compose pages hold a composition and a global snapshot observer until disposed.
        composePlayersPages.forEach(ComposePlayersPage::dispose)
        composePlayersPages.clear()
        composeConsolePages.forEach(ComposeConsolePage::dispose)
        composeConsolePages.clear()
        composeFilesPages.forEach(ComposeFilesPage::dispose)
        composeFilesPages.clear()
        composeAddonsPages.forEach(ComposeAddonsPage::dispose)
        composeAddonsPages.clear()
        composeServerSettingsPages.forEach(ComposeServerSettingsPage::dispose)
        composeServerSettingsPages.clear()
        composeBackupsPages.forEach(ComposeBackupsPage::dispose)
        composeBackupsPages.clear()
        composeProfilerPages.forEach(ComposeProfilerPage::dispose)
        composeProfilerPages.clear()
        composeEventsPages.forEach(ComposeEventsPage::dispose)
        composeEventsPages.clear()
        composeAuthPages.forEach(ComposeAuthPage::dispose)
        composeAuthPages.clear()
        composeActivityPages.forEach(ComposeActivityPage::dispose)
        composeActivityPages.clear()
        composeSettingsPages.forEach(ComposeSettingsOverviewPage::dispose)
        composeSettingsPages.clear()
    }

    override fun isPauseScreen(): Boolean = false

    internal fun activePageForTest(): String = activePageId

    internal fun quickJumpForTest(): QuickJump? = quickJump

    internal fun modalForTest(): VenusModalRequest? = modal

    internal fun filesPageForTest(): ComposeFilesPage = composeFilesPages.first()

    internal fun eventsPageForTest(): ComposeEventsPage = composeEventsPages.first()

    internal fun pathForTest(): List<String> = pageModules().flatMap { it.page.trail() }

    internal fun needForTest(pageId: String): PageAttention.Need? = needFor(pageId)

    internal fun isCompactForTest(): Boolean = compact

    internal fun geometryForTest(): UiShellGeometry = geometry

    internal fun gripForTest(): Bounds = gripBounds()

    internal fun navigationItemForTest(index: Int): Bounds = navigationItemBounds(index)

    internal fun isSafeModeForTest(): Boolean = safeMode

    internal fun historyPopupForTest(): MetricHistoryPopup? = popup as? MetricHistoryPopup

    internal fun popupForTest(): VenusPopup? = popup

    internal fun selectedPlayerForTest(): String? = playersPage?.selectedPlayerUuid()

    internal fun hiddenModulesForTest(): Set<String> = hiddenModuleIds

    internal fun moduleBoundsForTest(id: String): Bounds? = (modules[id] as? BaseUiModule)?.layoutBounds

    internal companion object {
        /** Sidebar dots already seen this game session, so they stay away until something new needs the player. */
        private val seenNeeds = mutableSetOf<String>()

        /** The panel waiting behind a link's question. */
        private var leftForLink: ModularVenusScreen? = null
        private const val PATH_RESERVE = 150
        private const val NEED_DOT = 5
        private const val DANGER_DOT = 9
        private const val QUICK_JUMP_W = 320
        private const val QUICK_JUMP_MIN_W = 140
        private const val QUICK_JUMP_INPUT = 24
        private const val QUICK_JUMP_ROW = 16
        private const val CARET_BLINK_MS = 500L

        /** The page the UI editor was opened from, for the panel it reopens. */
        private var pageAfterEditor: String? = null

        /** How much the content fades while it shows last known data. */
        private const val STALE_VEIL = 0.45f

        /** Modules that work without the server, so their pages are never greyed. */
        private val CLIENT_ONLY_MODULES =
            setOf(
                UiModuleType.AUTH_WORKFLOW,
                UiModuleType.SETTINGS_WORKFLOW,
                UiModuleType.SETTINGS_PROFILE,
                UiModuleType.SETTINGS_EFFECTS,
            )

        /** How long the top-bar logo takes to trace itself on the first panel open. */
        private const val LOGO_DRAW_MS = 900f

        /** Whether the top-bar logo has traced itself this game session; later opens show the whole mark. */
        private var logoTraced = false

        /** When the top-bar logo's spin started (UI clock), so it carries on across panel opens; -1 before. */
        private var logoSpinStart = -1L

        /** Side of the corner the panel is resized by. */
        private const val GRIP_SIZE = 12

        /** A panel dragged to more than this share of the window takes all of it. */
        private const val SNAP_FULL = 0.98f

        /** Room a navigation bar's item needs besides its icon and label. */
        private const val NAV_LABEL_ROOM = 13
        const val NAV_TOP = 10
        const val NAV_STEP = 28
        const val MIN_NAV_STEP = 16

        /** How long the pointer rests on a sidebar item before its tooltip shows. */
        private const val NAV_TIP_DELAY_MS = 600L

        /** The same for an item that shows only its icon. */
        private const val ICON_TIP_DELAY_MS = 200L

        /** The number keys that, with Ctrl, jump to the first nine sidebar items. */
        private val PAGE_KEYS =
            listOf(
                InputConstants.KEY_1,
                InputConstants.KEY_2,
                InputConstants.KEY_3,
                InputConstants.KEY_4,
                InputConstants.KEY_5,
                InputConstants.KEY_6,
                InputConstants.KEY_7,
                InputConstants.KEY_8,
                InputConstants.KEY_9,
            )

        /** The gap between groups in a top or bottom navigation bar. */
        const val GROUP_GAP = Space.SM

        // Odd, so the 9px icons sit exactly centered (an even size leaves them half a pixel off).
        const val CHROME_SIZE = 21

        /** How far the close and Use Default buttons start from the window's right edge. */
        const val CLOSE_OFFSET = 34
        const val RESET_OFFSET = 120
        const val MIN_FITTED_ROW = 8
        const val TOAST_WIDTH = 236
        const val TOAST_MARGIN = 14
        const val MODAL_WIDTH = 280
        const val MODAL_HEIGHT = 128
        const val MAX_CONFIRM_LABEL = 150
        const val MAX_TYPED = 64
        const val TRUST_WORD = "trust"
        const val TOAST_GAP = 6
        const val TOAST_RETRY_W = 40
        const val TOAST_CLOSE_W = 12
    }
}
