package dev.ilgax.venus.client.ui.editor

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.ModularVenusScreen
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusModal
import dev.ilgax.venus.client.ui.compose.composeKey
import dev.ilgax.venus.client.ui.compose.node.VenusNodeCanvas
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.compose.ui.SWITCH_H
import dev.ilgax.venus.client.ui.compose.ui.SWITCH_W
import dev.ilgax.venus.client.ui.compose.ui.drawDropdown
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.Motion
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.UiThemeRuntime
import dev.ilgax.venus.client.ui.core.VenusModalRequest
import dev.ilgax.venus.client.ui.core.VenusPalette
import dev.ilgax.venus.client.ui.core.VenusScale
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.layout.PanelSize
import dev.ilgax.venus.client.ui.module.UiModuleRegistry
import dev.ilgax.venus.client.ui.module.UiScreenServices
import dev.ilgax.venus.client.ui.profile.FactoryUiProfile
import dev.ilgax.venus.client.ui.profile.NavigationPlacement
import dev.ilgax.venus.client.ui.profile.UiLayoutMode
import dev.ilgax.venus.client.ui.profile.UiModuleInstance
import dev.ilgax.venus.client.ui.profile.UiModuleType
import dev.ilgax.venus.client.ui.profile.UiPlacement
import dev.ilgax.venus.client.ui.profile.UiProfile
import dev.ilgax.venus.client.ui.profile.UiShell
import dev.ilgax.venus.client.ui.profile.UiTheme
import dev.ilgax.venus.client.ui.render.ScissorStack
import dev.ilgax.venus.client.ui.render.TextRenderUtil
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.widget.VenusTextField
import dev.ilgax.venus.keybind.PanelKeybind
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.roundToInt

/**
 * Customize UI. Laid out so each thing has one obvious place:
 * - Top bar: profile name, undo/redo, which layout (Normal/Compact) you're editing, Cancel/Save.
 * - Left: the pages; click one to edit it, "+ Add page" below.
 * - Middle: the page's layout. Drag a card to move it, drag its corner to resize.
 * - Right: three tabs. "Edit" is about what you clicked (a card, or the page and
 *   what to add to it), "Look" is colors and spacing, "Profile" is save-as,
 *   share and per-server use.
 *
 * A section shows its everyday settings first and folds the rest under "Advanced". One with settings
 * ends in "Reset to default", which asks before it changes anything.
 */
class UiEditorScreen(
    private val services: UiScreenServices,
    source: UiProfile,
    private val serverAddress: String?,
) : Screen(Component.literal("Venus UI Editor")) {
    private val uiFont: Font get() = UiRuntime.font()

    private enum class Tab(
        val label: String,
    ) {
        EDIT("Edit"),
        LOOK("Look"),
        PROFILE("Profile"),
    }

    private var session = UiEditorSession(source, services.profiles)
    private var mode = UiLayoutMode.NORMAL
    private var modeChosen = false
    private var tab = Tab.EDIT
    private var selectedPageId =
        session.draft.pages
            .minByOrNull { it.order }!!
            .id
    private var selectedModuleId: String? = null

    /** The sections whose Advanced part is unfolded. */
    private val unfolded = mutableSetOf<String>()

    /** The question on screen ("Reset Colors?"), and which of its buttons has the keyboard. */
    private var modal: VenusModalRequest? = null
    private var modalFocus = VenusModal.FOCUS_CANCEL

    /** The open dropdown's menu, drawn over the editor and first to get clicks and keys. */
    private val menu = MenuState()
    private val menuCanvas = VenusNodeCanvas()
    private var panelScroll = 0
    private var panelContentHeight = 0
    private var themeToken = ThemeToken.ACCENT
    private var status = ""
    private var dragging = false
    private var resizing = false
    private val hovers = HoverSet()
    private val tabThumb = SegmentThumb()
    private val layoutThumb = SegmentThumb()
    private val segmentThumbs = mutableMapOf<String, SegmentThumb>()

    /** Click targets registered while drawing the right panel, checked in [mouseClicked]. */
    private val panelActions = mutableListOf<Pair<Bounds, () -> Unit>>()
    private var tabSegments: List<Bounds> = emptyList()
    private var layoutSegments: List<Bounds> = emptyList()

    private lateinit var profileName: VenusTextField
    private lateinit var nameField: VenusTextField
    private lateinit var hexField: VenusTextField

    override fun removed() {
        VenusScale.leave()
        super.removed()
    }

    override fun init() {
        // The editor runs at Venus' own GUI scale too, so it lays out like the panel it edits.
        if (VenusScale.enter()) {
            width = minecraft.window.guiScaledWidth
            height = minecraft.window.guiScaledHeight
        }
        UiThemeRuntime.activate(session.draft.theme)
        if (!modeChosen) {
            // Edit the layout the panel is actually showing at this window size, not always the normal one.
            mode = if (PanelSize.compactLayout(width, height)) UiLayoutMode.COMPACT else UiLayoutMode.NORMAL
            modeChosen = true
        }
        profileName = VenusTextField(uiFont, width = 140, placeholder = "Profile name")
        nameField = VenusTextField(uiFont, width = 140, placeholder = "Name")
        hexField = VenusTextField(uiFont, width = 140, placeholder = "RRGGBB")
        profileName.layout(profileNameBounds())
        profileName.setValue(session.draft.name)
        syncFields()
        addRenderableWidget(profileName.editBox())
        addRenderableWidget(nameField.editBox())
        addRenderableWidget(hexField.editBox())
    }

    override fun extractRenderState(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        Motion.frame()
        panelActions.clear()
        // A text size or face picked since the boxes were made moves them onto the new font; no-op otherwise.
        listOf(profileName, nameField, hexField).forEach { it.setFont(uiFont) }
        graphics.fill(0, 0, width, height, VenusTheme.BACKGROUND)
        menuCanvas.begin(graphics, uiFont)
        // Nothing behind a question or a menu reacts to the pointer.
        val free = modal == null && !menu.isOpen
        val x = if (free) mouseX else OFF_SCREEN
        val y = if (free) mouseY else OFF_SCREEN
        renderTopBar(graphics, x, y)
        renderPages(graphics, x, y)
        renderCanvas(graphics, x, y)
        renderPanel(graphics, x, y)
        super.extractRenderState(graphics, x, y, partialTick)
        menu.draw(menuCanvas, Bounds(0, 0, width, height), mouseX, mouseY)
        modal?.let { request ->
            VenusDraw.rect(graphics, 0, 0, width, height, VenusTheme.MODAL_SCRIM)
            VenusModal(modalBounds(request), request).render(graphics, uiFont, mouseX, mouseY, focus = modalFocus)
        }
    }

    // ------------------------------------------------------------------
    // Top bar
    // ------------------------------------------------------------------

    private fun renderTopBar(
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        VenusDraw.rect(g, Bounds(0, 0, width, TOP_HEIGHT), VenusTheme.TOP_BAR)
        VenusDraw.fadedSeparator(g, 0, TOP_HEIGHT - 1, width, VenusTheme.BORDER_BRIGHT)
        // The title and profile name only show when there is room left of the controls.
        val nameBounds = profileNameBounds()
        val showName = nameBounds.width >= 60
        profileName.setVisible(showName)
        if (showName) {
            profileName.layout(nameBounds)
            VenusDraw.eyebrow(g, uiFont, "Customize", 10, TOP_HEIGHT / 2 - uiFont.lineHeight / 2 + 1, VenusTheme.TEXT_MUTED)
            profileName.renderBackground(g, mouseX, mouseY)
        }

        button(g, "undo", "Undo", undoBounds(), mouseX, mouseY) { session.undo() }
        button(g, "redo", "Redo", redoBounds(), mouseX, mouseY) { session.redo() }
        layoutSegments =
            VenusControls.segmented(
                g,
                uiFont,
                layoutBounds(),
                listOf("Normal", "Compact"),
                if (mode == UiLayoutMode.NORMAL) 0 else 1,
                layoutThumb,
                hovers,
                mouseX,
                mouseY,
            )
        button(g, "cancel", "Cancel", cancelBounds(), mouseX, mouseY) { cancel() }
        button(g, "save", "Save", saveBounds(), mouseX, mouseY, VenusControls.Style.PRIMARY) { save() }
    }

    // ------------------------------------------------------------------
    // Pages (left)
    // ------------------------------------------------------------------

    private fun renderPages(
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        VenusDraw.rect(g, Bounds(0, TOP_HEIGHT, leftWidth, height - TOP_HEIGHT), VenusTheme.SIDEBAR)
        VenusDraw.eyebrow(g, uiFont, "Pages", 10, TOP_HEIGHT + 8, VenusTheme.TEXT_MUTED)
        val pages = session.draft.pages.sortedBy { it.order }
        pages.forEachIndexed { index, page ->
            val b = pageBounds(index)
            val selected = page.id == selectedPageId
            when {
                selected -> {
                    VenusDraw.roundRect(g, b, VenusTheme.ACTIVE)
                    VenusDraw.roundRect(g, Bounds(b.x + 1, b.y + 4, 2, b.height - 8), VenusTheme.ACCENT, 1)
                }
                b.contains(mouseX, mouseY) -> VenusDraw.roundRect(g, b, VenusTheme.HOVER)
            }
            VenusDraw.textTruncated(
                g,
                uiFont,
                page.title,
                b.x + 6,
                b.centerY - uiFont.lineHeight / 2 + 1,
                b.width - 12,
                VenusTheme.TEXT,
                false,
            )
            panelActions += b to { selectPage(page.id) }
        }
        val add = Bounds(8, pageBounds(pages.size).y + 4, leftWidth - 16, 20)
        button(g, "add-page", "+ Add page", add, mouseX, mouseY, VenusControls.Style.GHOST) {
            session.addPage()?.let { selectPage(it.id) }
        }
    }

    // ------------------------------------------------------------------
    // Layout canvas (middle)
    // ------------------------------------------------------------------

    private fun renderCanvas(
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val canvas = canvasBounds()
        VenusDraw.roundRect(g, canvas, VenusTheme.WINDOW)
        VenusDraw.roundOutline(g, canvas, VenusTheme.BORDER)
        val columnWidth = canvas.width.toDouble() / mode.columns
        for (column in 1 until mode.columns) {
            VenusDraw.vSeparator(
                g,
                canvas.x + (column * columnWidth).toInt(),
                canvas.y + 1,
                canvas.height - 2,
                VenusDraw.withAlpha(VenusTheme.BORDER, 0.5f),
            )
        }
        var y = canvas.y + rowHeight()
        while (y < canvas.bottom - 1) {
            VenusDraw.hSeparator(g, canvas.x + 1, y, canvas.width - 2, VenusDraw.withAlpha(VenusTheme.BORDER, 0.5f))
            y += rowHeight()
        }
        val placements = currentPlacements().filter { it.pageId == selectedPageId && it.visible }
        placements.forEach { placement ->
            val b = placementBounds(placement.moduleId) ?: return@forEach
            val selected = placement.moduleId == selectedModuleId
            val hovered = b.contains(mouseX, mouseY)
            VenusDraw.card(
                g,
                b,
                if (selected) VenusDraw.blendColor(VenusTheme.SURFACE, VenusTheme.ACCENT, 0.12f) else VenusTheme.SURFACE,
                when {
                    selected -> VenusTheme.ACCENT
                    hovered -> VenusTheme.BORDER_BRIGHT
                    else -> VenusTheme.BORDER
                },
            )
            // Short cards (small windows squeeze the rows) get their name centered instead of top-aligned.
            val nameY = if (b.height < uiFont.lineHeight + 12) b.centerY - uiFont.lineHeight / 2 + 1 else b.y + 6
            ScissorStack.with(g, b) {
                VenusDraw.textTruncated(g, uiFont, moduleName(placement.moduleId), b.x + 6, nameY, b.width - 12, VenusTheme.TEXT, false)
            }
            if (selected) {
                // Resize grip in the bottom-right corner.
                val grip = gripBounds(b)
                VenusDraw.roundRect(g, grip, VenusTheme.ACCENT, 2)
            }
        }
        if (placements.isEmpty()) {
            VenusDraw.textCentered(g, uiFont, "Empty page — add something from the Edit tab", canvas, VenusTheme.TEXT_MUTED, false)
        }
        val hint = "Drag to move · corner to resize · Del removes"
        VenusDraw.textTruncated(g, uiFont, status.ifEmpty { hint }, canvas.x, height - 14, canvas.width, VenusTheme.TEXT_DISABLED, false)
    }

    // ------------------------------------------------------------------
    // Right panel
    // ------------------------------------------------------------------

    private fun renderPanel(
        g: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val panel = panelBounds()
        VenusDraw.rect(g, panel, VenusTheme.SIDEBAR)
        tabSegments =
            VenusControls.segmented(
                g,
                uiFont,
                Bounds(panel.x + 8, panel.y + 8, panel.width - 16, 20),
                Tab.entries.map { it.label },
                tab.ordinal,
                tabThumb,
                hovers,
                mouseX,
                mouseY,
            )
        nameField.setVisible(false)
        hexField.setVisible(false)
        // The tab body scrolls when it is taller than the window.
        val viewport = panelViewport()
        val content = Bounds(viewport.x, viewport.y - panelScroll, viewport.width, viewport.height)
        val firstAction = panelActions.size
        ScissorStack.with(g, viewport) {
            when (tab) {
                Tab.EDIT -> renderEditTab(g, content, mouseX, mouseY)
                Tab.LOOK -> renderLookTab(g, content, mouseX, mouseY)
                Tab.PROFILE -> renderProfileTab(g, content, mouseX, mouseY)
            }
            if (nameField.editBox().visible) nameField.renderBackground(g, mouseX, mouseY)
            if (hexField.editBox().visible) hexField.renderBackground(g, mouseX, mouseY)
        }
        // Text boxes draw outside the clip, so hide any that are scrolled out of view.
        listOf(nameField, hexField).forEach { field ->
            if (field.editBox().visible && (field.bounds.y < viewport.y || field.bounds.bottom > viewport.bottom)) field.setVisible(false)
        }
        val contentBottom = panelActions.drop(firstAction).maxOfOrNull { it.first.bottom } ?: viewport.y
        panelContentHeight = contentBottom + panelScroll - viewport.y + 8
        panelScroll = panelScroll.coerceIn(0, (panelContentHeight - viewport.height).coerceAtLeast(0))
    }

    private fun renderEditTab(
        g: GuiGraphicsExtractor,
        area: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        var y = area.y
        val module = selectedModule()
        if (module != null) {
            y = header(g, "Selected card", area.x, y)
            y = nameRow(g, area, y, mouseX, mouseY) { session.renameModule(module.id, it) }
            if (module.type == UiModuleType.METRIC_CARD || module.type == UiModuleType.STAT_GRAPH) {
                y = label(g, "Shows", area.x, y)
                val current = METRICS.indexOfFirst { it.first == module.settings.primaryMetric }.coerceAtLeast(0)
                y =
                    dropdown(g, "metric", METRICS.map { it.second }, current, area, y, mouseX, mouseY) { i ->
                        val next = METRICS[i]
                        updateModule(
                            module.id,
                        ) { it.copy(settings = it.settings.copy(primaryMetric = next.first, secondaryMetric = next.third)) }
                    }
            }
            if (module.type == UiModuleType.ONLINE_PLAYERS || module.type == UiModuleType.PLAYERS_WORKFLOW) {
                y =
                    toggle(g, "heads", "Player pictures", module.settings.showPlayerHeads, area, y, mouseX, mouseY) { on ->
                        updateModule(module.id) { it.copy(settings = it.settings.copy(showPlayerHeads = on)) }
                    }
            }
            y =
                resetButton(g, area, y, mouseX, mouseY, "card", "Its name and settings go back to the default. It stays where it is.") {
                    SectionDefaults.card(it, module.id)
                }
            y += 6
            button(g, "remove-card", "Remove card", Bounds(area.x, y, area.width, 20), mouseX, mouseY, VenusControls.Style.DANGER) {
                session.deleteModule(module.id)
                selectedModuleId = null
                syncFields()
            }
            y += 26
            button(g, "deselect", "Done with this card", Bounds(area.x, y, area.width, 20), mouseX, mouseY, VenusControls.Style.GHOST) {
                selectedModuleId = null
                syncFields()
            }
            return
        }

        y = header(g, "Page", area.x, y)
        y = nameRow(g, area, y, mouseX, mouseY) { session.renamePage(selectedPageId, it) }
        if (SectionDefaults.hasPage(selectedPageId)) {
            val pageId = selectedPageId
            y =
                resetButton(
                    g,
                    area,
                    y,
                    mouseX,
                    mouseY,
                    "page",
                    "Its name, cards and their places go back to how Venus came. Cards you added to it are removed.",
                ) { SectionDefaults.page(it, pageId) }
        }
        y = header(g, "Add to this page", area.x, y + 4)
        ADDABLE.forEachIndexed { index, (type, label) ->
            if (index == BASIC_CARDS) y = fold(g, "cards", area, y, mouseX, mouseY)
            if (index >= BASIC_CARDS && "cards" !in unfolded) return@forEachIndexed
            val b = Bounds(area.x, y, area.width, 18)
            button(g, "add:$type", "+ $label", b, mouseX, mouseY, VenusControls.Style.SECONDARY) {
                val added = session.addModule(type, selectedPageId)
                selectedModuleId = added?.id
                status = if (added != null) "$label added" else "No room for $label on this page"
                syncFields()
            }
            y += 22
        }
        y += 6
        button(g, "delete-page", "Delete this page", Bounds(area.x, y, area.width, 20), mouseX, mouseY, VenusControls.Style.DANGER) {
            if (session.deletePage(selectedPageId)) {
                selectPage(
                    session.draft.pages
                        .minBy { it.order }
                        .id,
                )
                status = "Page deleted"
            }
        }
    }

    private fun renderLookTab(
        g: GuiGraphicsExtractor,
        area: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        val theme = session.draft.theme
        val shell = session.draft.shell
        var y = header(g, "Colors", area.x, area.y)
        y = label(g, "Accent", area.x, y)
        y = swatches(g, ACCENTS, theme.accent, area, y, mouseX, mouseY) { c -> changeTheme { it.copy(accent = c) } }
        y = label(g, "Second accent", area.x, y)
        y = swatches(g, ACCENTS_2, theme.accentSecondary, area, y, mouseX, mouseY) { c -> changeTheme { it.copy(accentSecondary = c) } }
        y = fold(g, "colors", area, y, mouseX, mouseY)
        if ("colors" in unfolded) y = renderColorToken(g, area, y, mouseX, mouseY)
        y =
            resetButton(g, area, y, mouseX, mouseY, "colors", "Every color goes back to the default, also the ones under Advanced.") {
                SectionDefaults.colors(it)
            }

        y = header(g, "Layout", area.x, y + 6)
        y = label(g, "Spacing", area.x, y)
        y =
            stepper(g, "spacing", "${theme.spacing}", area, y, mouseX, mouseY) { d ->
                changeTheme { it.copy(spacing = (it.spacing + d * 2).coerceIn(0, 32)) }
            }
        y = label(g, "Menu", area.x, y)
        y =
            choice(
                g,
                "nav",
                NAV_OPTIONS.map {
                    it.second
                },
                NAV_OPTIONS.indexOfFirst { it.first == shell.navigationPlacement },
                area,
                y,
                mouseX,
                mouseY,
            ) { i ->
                changeShell { it.copy(navigationPlacement = NAV_OPTIONS[i].first) }
            }
        y = fold(g, "layout", area, y, mouseX, mouseY)
        if ("layout" in unfolded) y = renderLayoutExtras(g, area, y, mouseX, mouseY)
        resetButton(
            g,
            area,
            y,
            mouseX,
            mouseY,
            "layout",
            "Spacing, corners, menu, top bar and background dim go back to the default. Your pages and cards stay.",
        ) { SectionDefaults.layout(it) }
    }

    /** The Layout settings most people leave alone. */
    private fun renderLayoutExtras(
        g: GuiGraphicsExtractor,
        area: Bounds,
        top: Int,
        mouseX: Int,
        mouseY: Int,
    ): Int {
        val theme = session.draft.theme
        val shell = session.draft.shell
        var y = label(g, "Corner roundness", area.x, top)
        y =
            stepper(g, "radius", "${theme.cornerRadius}", area, y, mouseX, mouseY) { d ->
                changeTheme { it.copy(cornerRadius = (it.cornerRadius + d).coerceIn(0, 16)) }
            }
        y =
            toggle(g, "topbar", "Top bar", shell.showTopBar, area, y, mouseX, mouseY) { on ->
                changeShell { it.copy(showTopBar = on) }
            }
        y = label(g, "Background dim", area.x, y)
        return stepper(g, "dim", "${(shell.backgroundOpacity * 100).roundToInt()}%", area, y, mouseX, mouseY) { d ->
            changeShell { it.copy(backgroundOpacity = (((it.backgroundOpacity + d * 0.05f) * 20).roundToInt() / 20f).coerceIn(0f, 1f)) }
        }
    }

    /** Any single color, by name and hex value. */
    private fun renderColorToken(
        g: GuiGraphicsExtractor,
        area: Bounds,
        top: Int,
        mouseX: Int,
        mouseY: Int,
    ): Int {
        val y =
            dropdown(g, "token", ThemeToken.entries.map { it.label }, themeToken.ordinal, area, top, mouseX, mouseY) { i ->
                themeToken = ThemeToken.entries[i]
                hexField.setValue(themeToken.hex(session.draft.theme))
            }
        val preview = Bounds(area.x, y, 20, 20)
        VenusDraw.roundRect(g, preview, themeToken.value(session.draft.theme), 4)
        VenusDraw.roundOutline(g, preview, VenusTheme.BORDER_BRIGHT, 4)
        hexField.layout(Bounds(area.x + 26, y, area.width - 26 - 46, 20))
        hexField.setVisible(true)
        button(g, "set-color", "Set", Bounds(area.right - 40, y, 40, 20), mouseX, mouseY) { setThemeColor() }
        return y + 26
    }

    private fun renderProfileTab(
        g: GuiGraphicsExtractor,
        area: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        var y = header(g, "Profiles", area.x, area.y)
        val profiles = services.profiles.allProfiles()
        val index = profiles.indexOfFirst { it.id == session.original.id }.coerceAtLeast(0)
        y = label(g, "Editing", area.x, y)
        y =
            dropdown(g, "profile", profiles.map { it.name }, index, area, y, mouseX, mouseY) { i ->
                if (i != index) minecraft.gui.setScreen(UiEditorScreen(services, profiles[i], serverAddress))
            }
        y =
            rowButton(g, "duplicate", "Save as a copy", area, y, mouseX, mouseY) {
                persist("Could not duplicate profile") {
                    val copy = services.profiles.editableCopy(session.draft)
                    services.profiles.saveProfile(copy)
                    minecraft.gui.setScreen(UiEditorScreen(services, copy, serverAddress))
                }
            }
        y =
            rowButton(
                g,
                "server",
                if (serverAddress ==
                    null
                ) {
                    "Use on this server (join one first)"
                } else {
                    "Use on this server"
                },
                area,
                y,
                mouseX,
                mouseY,
            ) {
                val address = serverAddress
                if (address == null) {
                    status = "Join a server to use this profile there"
                } else {
                    persist("Could not assign profile") {
                        services.profiles.saveProfile(session.draft)
                        services.profiles.assignCurrentServer(address, session.draft.id)
                        status = "Used on $address"
                    }
                }
            }
        y = header(g, "Share", area.x, y + 4)
        y =
            rowButton(g, "export", "Copy profile code", area, y, mouseX, mouseY) {
                minecraft.keyboardHandler.setClipboard(services.profiles.export(session.draft))
                status = "Profile code copied"
            }
        y =
            rowButton(g, "import", "Paste profile code", area, y, mouseX, mouseY) {
                runCatching { services.profiles.importAsCopy(minecraft.keyboardHandler.clipboard) }
                    .onSuccess { minecraft.gui.setScreen(UiEditorScreen(services, it, serverAddress)) }
                    .onFailure { status = it.message ?: "That isn't a valid profile code" }
            }
        y += 6
        button(g, "delete-profile", "Delete profile", Bounds(area.x, y, area.width, 20), mouseX, mouseY, VenusControls.Style.DANGER) {
            if (services.profiles.file.profiles
                    .none { it.id == session.draft.id }
            ) {
                status = "Factory Default can't be deleted"
            } else {
                persist("Could not delete profile") {
                    services.profiles.delete(session.draft.id)
                    minecraft.gui.setScreen(UiEditorScreen(services, services.profiles.resolve(serverAddress), serverAddress))
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Panel building blocks (each registers its own click target)
    // ------------------------------------------------------------------

    private fun header(
        g: GuiGraphicsExtractor,
        title: String,
        x: Int,
        y: Int,
    ): Int {
        VenusDraw.eyebrow(g, uiFont, title, x, y, VenusTheme.TEXT_MUTED)
        return y + uiFont.lineHeight + 6
    }

    /** The "Advanced" line that shows or hides the rest of [section]. */
    private fun fold(
        g: GuiGraphicsExtractor,
        section: String,
        area: Bounds,
        y: Int,
        mouseX: Int,
        mouseY: Int,
    ): Int {
        val line = Bounds(area.x, y, area.width, 14)
        VenusDraw.text(
            g,
            uiFont,
            if (section in unfolded) "- Advanced" else "+ Advanced",
            line.x,
            line.y + 3,
            if (line.contains(mouseX, mouseY)) VenusTheme.TEXT else VenusTheme.TEXT_MUTED,
        )
        panelActions += line to { if (!unfolded.remove(section)) unfolded += section }
        return line.bottom + 6
    }

    /** "Reset to default" for the section called [name]; [message] says what goes back. Asks before doing it. */
    private fun resetButton(
        g: GuiGraphicsExtractor,
        area: Bounds,
        y: Int,
        mouseX: Int,
        mouseY: Int,
        name: String,
        message: String,
        reset: (UiProfile) -> UiProfile,
    ): Int {
        button(g, "reset:$name", "Reset to default", Bounds(area.x, y, area.width, 20), mouseX, mouseY, VenusControls.Style.GHOST) {
            if (reset(session.draft) == session.draft) {
                status = "Already the default"
            } else {
                ask(
                    VenusModalRequest(ModalKind.WARN, "Reset $name?", "$message Undo brings it back.", "Reset $name", onConfirm = {
                        status = if (session.change(reset)) "Reset to default" else "Could not reset: a card it needs is in use elsewhere"
                        UiThemeRuntime.activate(session.draft.theme)
                        syncFields()
                    }),
                )
            }
        }
        return y + 24
    }

    /** Puts [request] over the editor, with Cancel focused. */
    private fun ask(request: VenusModalRequest) {
        focused = null
        modal = request
        modalFocus = VenusModal.FOCUS_CANCEL
    }

    private fun answer(confirm: Boolean) {
        val request = modal ?: return
        modal = null
        if (confirm) request.onConfirm() else request.onCancel()
    }

    private fun modalBounds(request: VenusModalRequest): Bounds {
        val w = minOf(MODAL_WIDTH, width - 16)
        val h = VenusModal.heightFor(uiFont, request, w)
        return Bounds((width - w) / 2, (height - h) / 2, w, h)
    }

    private fun label(
        g: GuiGraphicsExtractor,
        text: String,
        x: Int,
        y: Int,
    ): Int {
        VenusDraw.text(g, uiFont, text, x, y, VenusTheme.TEXT_DISABLED, false)
        return y + uiFont.lineHeight + 3
    }

    private fun button(
        g: GuiGraphicsExtractor,
        key: String,
        label: String,
        bounds: Bounds,
        mouseX: Int,
        mouseY: Int,
        style: VenusControls.Style = VenusControls.Style.SECONDARY,
        action: () -> Unit,
    ) {
        VenusControls.button(g, uiFont, bounds, label, hovers.value("btn:$key", bounds.contains(mouseX, mouseY)), style)
        panelActions += bounds to {
            action()
            UiThemeRuntime.activate(session.draft.theme)
        }
    }

    private fun rowButton(
        g: GuiGraphicsExtractor,
        key: String,
        label: String,
        area: Bounds,
        y: Int,
        mouseX: Int,
        mouseY: Int,
        action: () -> Unit,
    ): Int {
        button(g, key, label, Bounds(area.x, y, area.width, 20), mouseX, mouseY, action = action)
        return y + 24
    }

    /** A row showing the current choice; a click opens a menu of all of them. */
    private fun dropdown(
        g: GuiGraphicsExtractor,
        key: String,
        options: List<String>,
        selected: Int,
        area: Bounds,
        y: Int,
        mouseX: Int,
        mouseY: Int,
        pick: (Int) -> Unit,
    ): Int {
        val b = Bounds(area.x, y, area.width, 20)
        val open = menu.isOpenFor(key)
        val hover = hovers.value("menu:$key", open || b.contains(mouseX, mouseY))
        menuCanvas.begin(g, uiFont)
        drawDropdown(menuCanvas, b, options[selected], null, hover, open)
        panelActions += b to {
            menu.open(key, b, options, selected) { i ->
                pick(i)
                UiThemeRuntime.activate(session.draft.theme)
            }
        }
        return y + 26
    }

    /** A row with a label at the left and a switch at the right; a click anywhere on it flips the switch. */
    private fun toggle(
        g: GuiGraphicsExtractor,
        key: String,
        label: String,
        on: Boolean,
        area: Bounds,
        y: Int,
        mouseX: Int,
        mouseY: Int,
        set: (Boolean) -> Unit,
    ): Int {
        val row = Bounds(area.x, y, area.width, 20)
        val hover = hovers.value("switch:$key", row.contains(mouseX, mouseY))
        VenusDraw.text(g, uiFont, label, row.x, row.centerY - uiFont.lineHeight / 2 + 1, VenusTheme.TEXT_DISABLED, false)
        val track = Bounds(row.right - SWITCH_W, row.centerY - SWITCH_H / 2, SWITCH_W, SWITCH_H)
        VenusControls.switch(g, track, hovers.value("on:$key", on), hover)
        panelActions += row to { set(!on) }
        return y + 26
    }

    /** "‹ value ›" row: the arrows nudge a number. */
    private fun stepper(
        g: GuiGraphicsExtractor,
        key: String,
        value: String,
        area: Bounds,
        y: Int,
        mouseX: Int,
        mouseY: Int,
        step: (Int) -> Unit,
    ): Int {
        val minus = Bounds(area.x, y, 20, 20)
        val plus = Bounds(area.right - 20, y, 20, 20)
        button(g, "$key-", "‹", minus, mouseX, mouseY) { step(-1) }
        button(g, "$key+", "›", plus, mouseX, mouseY) { step(1) }
        val middle = Bounds(minus.right + 4, y, plus.x - minus.right - 8, 20)
        VenusDraw.roundRect(g, middle, VenusDraw.withAlpha(VenusTheme.BACKGROUND, 0.55f))
        VenusDraw.textCentered(g, uiFont, TextRenderUtil.truncate(uiFont, value, middle.width - 8), middle, VenusTheme.TEXT, false)
        return y + 26
    }

    private fun choice(
        g: GuiGraphicsExtractor,
        key: String,
        options: List<String>,
        selected: Int,
        area: Bounds,
        y: Int,
        mouseX: Int,
        mouseY: Int,
        pick: (Int) -> Unit,
    ): Int {
        val thumb = segmentThumbs.getOrPut(key) { SegmentThumb() }
        val segments =
            VenusControls.segmented(
                g,
                uiFont,
                Bounds(area.x, y, area.width, 20),
                options,
                selected,
                thumb,
                hovers,
                mouseX,
                mouseY,
            )
        segments.forEachIndexed { i, b -> panelActions += b to { pick(i) } }
        return y + 26
    }

    private fun swatches(
        g: GuiGraphicsExtractor,
        colors: List<Int>,
        current: Int,
        area: Bounds,
        y: Int,
        mouseX: Int,
        mouseY: Int,
        pick: (Int) -> Unit,
    ): Int {
        val size = 16
        val gap = ((area.width - colors.size * size) / (colors.size - 1).coerceAtLeast(1)).coerceAtLeast(2)
        colors.forEachIndexed { i, color ->
            val b = Bounds(area.x + i * (size + gap), y, size, size)
            VenusDraw.roundRect(g, b, color, size / 2)
            val ring =
                when {
                    color == current -> VenusTheme.TEXT
                    b.contains(mouseX, mouseY) -> VenusTheme.BORDER_BRIGHT
                    else -> VenusDraw.withAlpha(VenusTheme.LIGHT, 0.10f)
                }
            VenusDraw.roundOutline(g, b, ring, size / 2)
            panelActions += b to { pick(color) }
        }
        return y + size + 10
    }

    /** Name box plus a Rename button for the selected card or page. */
    private fun nameRow(
        g: GuiGraphicsExtractor,
        area: Bounds,
        y: Int,
        mouseX: Int,
        mouseY: Int,
        rename: (String) -> Boolean,
    ): Int {
        nameField.layout(Bounds(area.x, y, area.width - 66, 20))
        nameField.setVisible(true)
        button(g, "rename", "Rename", Bounds(area.right - 62, y, 62, 20), mouseX, mouseY) {
            status = if (rename(nameField.value)) "Renamed" else "That name can't be used"
        }
        return y + 28
    }

    // ------------------------------------------------------------------
    // Input
    // ------------------------------------------------------------------

    override fun mouseClicked(
        event: MouseButtonEvent,
        doubleClick: Boolean,
    ): Boolean {
        val x = event.x().toInt()
        val y = event.y().toInt()
        modal?.let { request ->
            if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return true
            val dialog = VenusModal(modalBounds(request), request)
            when {
                dialog.confirmBounds(uiFont).contains(x, y) -> answer(true)
                dialog.cancelBounds(uiFont).contains(x, y) || !dialog.bounds.contains(x, y) -> answer(false)
            }
            return true
        }
        if (menu.isOpen) {
            menu.click(x, y, event.button() == InputConstants.MOUSE_BUTTON_LEFT)
            return true
        }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick)
        tabSegments.forEachIndexed { i, b ->
            if (b.contains(x, y)) {
                tab = Tab.entries[i]
                panelScroll = 0
                return true
            }
        }
        layoutSegments.forEachIndexed { i, b ->
            if (b.contains(x, y)) {
                mode = if (i == 0) UiLayoutMode.NORMAL else UiLayoutMode.COMPACT
                return true
            }
        }
        // Text boxes first, so clicking one focuses it instead of a button behind it.
        if (super.mouseClicked(event, doubleClick) && focused is EditBox) return true
        val inPanel = panelBounds().contains(x, y)
        if (inPanel && !panelViewport().contains(x, y)) return true
        panelActions.lastOrNull { it.first.contains(x, y) }?.let {
            it.second()
            return true
        }
        if (canvasBounds().contains(x, y)) {
            val hit =
                currentPlacements()
                    .filter { it.pageId == selectedPageId && it.visible }
                    .asReversed()
                    .firstOrNull { placementBounds(it.moduleId)?.contains(x, y) == true }
            if (hit != null) {
                val b = placementBounds(hit.moduleId)!!
                val wasSelected = hit.moduleId == selectedModuleId
                selectedModuleId = hit.moduleId
                resizing = wasSelected && gripBounds(b).let { Bounds(it.x - 3, it.y - 3, it.width + 6, it.height + 6) }.contains(x, y)
                dragging = !resizing
                tab = Tab.EDIT
            } else {
                selectedModuleId = null
            }
            syncFields()
            return true
        }
        return false
    }

    override fun mouseDragged(
        event: MouseButtonEvent,
        dragX: Double,
        dragY: Double,
    ): Boolean {
        val moduleId = selectedModuleId ?: return super.mouseDragged(event, dragX, dragY)
        if (!dragging && !resizing) return super.mouseDragged(event, dragX, dragY)
        val canvas = canvasBounds()
        val columnWidth = canvas.width.toDouble() / mode.columns
        val column = ((event.x() - canvas.x) / columnWidth).toInt().coerceIn(0, mode.columns - 1)
        val row = ((event.y() - canvas.y) / rowHeight()).toInt().coerceAtLeast(0)
        val placement = currentPlacements().first { it.moduleId == moduleId }
        if (resizing) {
            session.resize(moduleId, mode, (column - placement.column + 1).coerceAtLeast(1), (row - placement.row + 1).coerceAtLeast(1))
        } else {
            session.move(moduleId, mode, column.coerceAtMost(mode.columns - placement.width), row)
        }
        return true
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double,
    ): Boolean {
        if (modal != null) return true
        if (menu.isOpen) {
            menu.scroll(verticalAmount)
            return true
        }
        if (!panelBounds().contains(mouseX, mouseY)) return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
        val max = (panelContentHeight - panelViewport().height).coerceAtLeast(0)
        panelScroll = (panelScroll - (verticalAmount * 20).toInt()).coerceIn(0, max)
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (dragging || resizing) {
            dragging = false
            resizing = false
            return true
        }
        return super.mouseReleased(event)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (PanelKeybind.matchesRecovery(event)) {
            minecraft.gui.setScreen(ModularVenusScreen(services, FactoryUiProfile.profile, safeMode = true))
            return true
        }
        if (modal != null) {
            when (event.key()) {
                InputConstants.KEY_ESCAPE -> answer(false)
                InputConstants.KEY_TAB -> modalFocus = 1 - modalFocus
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> answer(modalFocus == VenusModal.FOCUS_CONFIRM)
            }
            return true
        }
        if (menu.isOpen) {
            menu.key(composeKey(event.key()))
            return true
        }
        if (focused is EditBox) {
            if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_ESCAPE) {
                focused = null
                return true
            }
            return super.keyPressed(event)
        }
        if (event.key() == InputConstants.KEY_ESCAPE) {
            cancel()
            return true
        }
        if (event.modifiers() and InputConstants.MOD_CONTROL != 0) {
            // Shortcuts follow the keyboard layout (SDL keycode), like vanilla's copy/paste.
            if (event.shortcutKey() == InputConstants.KEYCODE_Z) return session.undo()
            if (event.shortcutKey() == InputConstants.KEYCODE_Y) return session.redo()
            if (event.shortcutKey() == 's'.code) return true.also { save() }
        }
        val moduleId = selectedModuleId
        if (moduleId != null) {
            if (event.key() == InputConstants.KEY_DELETE || event.key() == InputConstants.KEY_BACKSPACE) {
                return session.deleteModule(moduleId).also {
                    selectedModuleId = null
                    syncFields()
                }
            }
            val placement = currentPlacements().first { it.moduleId == moduleId }
            val resize = event.modifiers() and InputConstants.MOD_SHIFT != 0
            return when (event.key()) {
                InputConstants.KEY_LEFT -> nudge(moduleId, placement, -1, 0, resize)
                InputConstants.KEY_RIGHT -> nudge(moduleId, placement, 1, 0, resize)
                InputConstants.KEY_UP -> nudge(moduleId, placement, 0, -1, resize)
                InputConstants.KEY_DOWN -> nudge(moduleId, placement, 0, 1, resize)
                else -> super.keyPressed(event)
            }
        }
        return super.keyPressed(event)
    }

    private fun nudge(
        moduleId: String,
        placement: UiPlacement,
        dx: Int,
        dy: Int,
        resize: Boolean,
    ): Boolean =
        if (resize) {
            session.resize(moduleId, mode, placement.width + dx, placement.height + dy)
        } else {
            session.move(moduleId, mode, placement.column + dx, placement.row + dy)
        }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    private fun save() {
        session.renameProfile(profileName.value)
        persist("Could not save profile") {
            minecraft.gui.setScreen(ModularVenusScreen(services, session.apply()))
        }
    }

    /** Profile persistence can fail (disk errors, profile limit); report it instead of crashing the client. */
    private fun persist(
        failure: String,
        action: () -> Unit,
    ) {
        runCatching(action).onFailure { status = "$failure: ${it.message ?: it.javaClass.simpleName}" }
    }

    private fun cancel() {
        minecraft.gui.setScreen(ModularVenusScreen(services, session.original))
    }

    private fun selectPage(pageId: String) {
        selectedPageId = pageId
        selectedModuleId = null
        tab = Tab.EDIT
        syncFields()
    }

    private fun setThemeColor() {
        val raw = hexField.value.removePrefix("#")
        val color = raw.toLongOrNull(16)?.toInt()
        if (color == null || raw.length !in setOf(6, 8)) {
            status = "Use a color like F2C27F"
            return
        }
        val argb = if (raw.length == 6) color or 0xFF000000.toInt() else color
        if (changeTheme { themeToken.set(it, argb) }) {
            status = UiThemeRuntime.contrastWarnings(session.draft.theme).firstOrNull() ?: "Color updated"
        }
    }

    private fun changeTheme(transform: (UiTheme) -> UiTheme): Boolean = session.change { it.copy(theme = transform(it.theme)) }

    private fun changeShell(transform: (UiShell) -> UiShell) {
        session.change { it.copy(shell = transform(it.shell)) }
    }

    private fun updateModule(
        id: String,
        transform: (UiModuleInstance) -> UiModuleInstance,
    ) {
        session.change { profile -> profile.copy(modules = profile.modules.map { if (it.id == id) transform(it) else it }) }
    }

    private fun selectedModule(): UiModuleInstance? = selectedModuleId?.let { id -> session.draft.modules.firstOrNull { it.id == id } }

    private fun moduleName(moduleId: String): String {
        val module = session.draft.modules.first { it.id == moduleId }
        return module.title ?: UiModuleRegistry.builtIn.descriptor(module.type).displayName
    }

    private fun syncFields() {
        val module = selectedModule()
        val page = session.draft.pages.firstOrNull { it.id == selectedPageId }
        if (::nameField.isInitialized) nameField.setValue(module?.title ?: page?.title.orEmpty())
        if (::hexField.isInitialized) hexField.setValue(themeToken.hex(session.draft.theme))
        if (::profileName.isInitialized && !profileName.isFocused) profileName.setValue(session.draft.name)
    }

    // ------------------------------------------------------------------
    // Geometry
    // ------------------------------------------------------------------

    private fun currentPlacements() =
        if (mode == UiLayoutMode.NORMAL) session.draft.normalLayout.placements else session.draft.compactLayout.placements

    private fun placementBounds(moduleId: String): Bounds? {
        val placement = currentPlacements().firstOrNull { it.moduleId == moduleId } ?: return null
        val canvas = canvasBounds()
        val columnWidth = canvas.width.toDouble() / mode.columns
        return Bounds(
            canvas.x + (placement.column * columnWidth).toInt() + 2,
            canvas.y + placement.row * rowHeight() + 2,
            (placement.width * columnWidth).toInt() - 4,
            placement.height * rowHeight() - 4,
        )
    }

    /** Side columns scale with the window so the layout grid keeps most of the room. */
    private val leftWidth: Int get() = (width * 0.2f).roundToInt().coerceIn(84, 140)

    private val rightWidth: Int get() = (width * 0.34f).roundToInt().coerceIn(150, 210)

    /** Grid rows shrink so the whole page fits the canvas without scrolling. */
    private fun rowHeight(): Int {
        val rows = currentPlacements().filter { it.pageId == selectedPageId && it.visible }.maxOfOrNull { it.row + it.height } ?: 6
        val canvasHeight = canvasBounds().height
        // Two spare rows below the content so cards can be dragged downward.
        val withSpare = canvasHeight / (rows + 2).coerceAtLeast(6)
        if (withSpare >= MIN_ROW_HEIGHT) return withSpare.coerceAtMost(MAX_ROW_HEIGHT)
        // On a short canvas, give up the spare rows first and only then go below the
        // usual minimum, so cards never run past the canvas into the hint line.
        val contentOnly = canvasHeight / rows.coerceAtLeast(1)
        return contentOnly.coerceAtMost(MIN_ROW_HEIGHT).coerceAtLeast(1)
    }

    private fun gripBounds(card: Bounds) = Bounds(card.right - 8, card.bottom - 8, 6, 6)

    private fun profileNameBounds() = Bounds(78, (TOP_HEIGHT - 20) / 2, minOf(140, undoBounds().x - 8 - 78), 20)

    private fun saveBounds() = Bounds(width - 60, (TOP_HEIGHT - 20) / 2, 52, 20)

    private fun cancelBounds() = Bounds(width - 120, (TOP_HEIGHT - 20) / 2, 56, 20)

    private fun layoutBounds() = Bounds(width - 270, (TOP_HEIGHT - 20) / 2, 142, 20)

    private fun redoBounds() = Bounds(width - 316, (TOP_HEIGHT - 20) / 2, 40, 20)

    private fun undoBounds() = Bounds(width - 360, (TOP_HEIGHT - 20) / 2, 40, 20)

    private fun pageBounds(index: Int) = Bounds(8, TOP_HEIGHT + 22 + index * 24, leftWidth - 16, 20)

    private fun panelViewport(): Bounds {
        val panel = panelBounds()
        return Bounds(panel.x + 10, panel.y + 36, panel.width - 20, panel.height - 40)
    }

    private fun panelBounds() = Bounds(width - rightWidth, TOP_HEIGHT, rightWidth, height - TOP_HEIGHT)

    private fun canvasBounds() = Bounds(leftWidth + 8, TOP_HEIGHT + 8, width - leftWidth - rightWidth - 16, height - TOP_HEIGHT - 26)

    private companion object {
        const val TOP_HEIGHT = 32
        const val MIN_ROW_HEIGHT = 14
        const val MAX_ROW_HEIGHT = 24
        const val MODAL_WIDTH = 280

        /** A pointer position nothing is under. */
        const val OFF_SCREEN = -1000

        /** How many of [ADDABLE] show before the Advanced fold. */
        const val BASIC_CARDS = 6

        /** Cards you can add, in plain words. Full-page workflows live on their own pages already. */
        val ADDABLE =
            listOf(
                UiModuleType.METRIC_CARD to "Number card",
                UiModuleType.STAT_GRAPH to "Graph",
                UiModuleType.ONLINE_PLAYERS to "Online players",
                UiModuleType.CONSOLE_FEED to "Live console",
                UiModuleType.ACTIVE_TRANSFERS to "File transfers",
                UiModuleType.SERVER_STATUS to "Server banner",
                UiModuleType.CONSOLE_LOG to "Console log",
                UiModuleType.CONSOLE_INPUT to "Command box",
                UiModuleType.SETTINGS_PROFILE to "UI profile card",
                UiModuleType.SETTINGS_EFFECTS to "Effects card",
                UiModuleType.ADDONS_WORKFLOW to "Plugins / Mods",
                UiModuleType.EVENTS_WORKFLOW to "Events",
                UiModuleType.PROFILER_WORKFLOW to "Profiler",
                UiModuleType.BACKUPS_WORKFLOW to "Backups",
                UiModuleType.ACTIVITY_WORKFLOW to "Activity",
                UiModuleType.SERVER_SETTINGS_WORKFLOW to "Server Settings",
            )

        /** What a number card or graph can show: metric, label, and the metric it's shown against. */
        val METRICS =
            listOf(
                Triple("tps", "TPS", "mspt"),
                Triple("mspt", "MSPT", "tps"),
                Triple("ram_used", "Memory", "ram_max"),
                Triple("online_players", "Players", "max_players"),
                Triple("uptime", "Uptime", null),
            )

        val NAV_OPTIONS =
            listOf(
                NavigationPlacement.LEFT to "Left",
                NavigationPlacement.TOP to "Top",
                NavigationPlacement.RIGHT to "Right",
            )

        val ACCENTS = VenusPalette.ACCENT_SWATCHES
        val ACCENTS_2 = VenusPalette.SECOND_ACCENT_SWATCHES
    }
}

private enum class ThemeToken {
    BACKGROUND,
    WINDOW,
    TOP_BAR,
    NAVIGATION,
    SURFACE,
    RAISED,
    HOVER,
    ACTIVE,
    BORDER,
    ACCENT,
    ACCENT_2,
    TEXT,
    TEXT_MUTED,
    SUCCESS,
    WARNING,
    DANGER,
    ;

    fun value(theme: UiTheme): Int =
        when (this) {
            BACKGROUND -> theme.background
            WINDOW -> theme.window
            TOP_BAR -> theme.topBar
            NAVIGATION -> theme.navigation
            SURFACE -> theme.surface
            RAISED -> theme.raised
            HOVER -> theme.hover
            ACTIVE -> theme.active
            BORDER -> theme.border
            ACCENT -> theme.accent
            ACCENT_2 -> theme.accentSecondary
            TEXT -> theme.text
            TEXT_MUTED -> theme.textMuted
            SUCCESS -> theme.success
            WARNING -> theme.warning
            DANGER -> theme.danger
        }

    fun set(
        theme: UiTheme,
        value: Int,
    ): UiTheme =
        when (this) {
            BACKGROUND -> theme.copy(background = value)
            WINDOW -> theme.copy(window = value)
            TOP_BAR -> theme.copy(topBar = value)
            NAVIGATION -> theme.copy(navigation = value)
            SURFACE -> theme.copy(surface = value)
            RAISED -> theme.copy(raised = value)
            HOVER -> theme.copy(hover = value)
            ACTIVE -> theme.copy(active = value)
            BORDER -> theme.copy(border = value)
            ACCENT -> theme.copy(accent = value)
            ACCENT_2 -> theme.copy(accentSecondary = value)
            TEXT -> theme.copy(text = value)
            TEXT_MUTED -> theme.copy(textMuted = value)
            SUCCESS -> theme.copy(success = value)
            WARNING -> theme.copy(warning = value)
            DANGER -> theme.copy(danger = value)
        }

    fun hex(theme: UiTheme): String = "%08X".format(value(theme))

    val label: String get() = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
}
