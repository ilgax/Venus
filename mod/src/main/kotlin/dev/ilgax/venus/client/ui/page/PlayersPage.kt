package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.component.VenusPlayerHead
import dev.ilgax.venus.client.ui.component.VenusPlayerRow
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusEffects
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.ScissorStack
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.widget.SearchFilter
import dev.ilgax.venus.client.ui.widget.VenusList
import dev.ilgax.venus.client.ui.widget.VenusSearchField
import dev.ilgax.venus.client.ui.widget.VenusTextField
import dev.ilgax.venus.client.ui.widget.scrollbarForList
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.SessionState
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * Players page. Search field, segmented online/offline filter, scrollable
 * player list, and a selected-player profile view. Player actions are
 * callbacks — the page does not invent network packets. Unsupported actions
 * are omitted.
 *
 * Existing Venus player data: [SessionState.latestPlayerList] (summary) and
 * [SessionState.latestPlayerDetail] (detail with health/gamemode/world/pos).
 * Actions: heal, feed, kill, set_game_mode, set_whitelisted, set_blocked,
 * set_operator, teleport_admin_to_player, teleport_player_to_admin — all
 * routed through [sendPlayerAction].
 */
class PlayersPage(
    private val requestPlayerList: () -> Unit,
    private val requestPlayerDetail: (String) -> Unit,
    private val sendPlayerAction: (String, String, Any?) -> String,
    private val showPlayerHeads: () -> Boolean = { true },
    /** Asks before a destructive action (title, message, action); runs it directly when no confirm UI is wired. */
    private val confirm: (String, String, () -> Unit) -> Unit = { _, _, action -> action() },
    /** name, list (whitelist, ban or operator), reason */
    private val sendPlayerAdd: (String, String, String?) -> String = { _, _, _ -> "" },
    /** Whether the server keeps player history: gates the extra filters, tiles, actions and the Add player button. */
    private val historySupported: () -> Boolean = { SessionState.serverProtocol.supports(VenusProtocol.PLAYER_HISTORY) },
) : VenusPageContract {
    private var contentBounds: Bounds = Bounds(0, 0, 0, 0)

    // The ban and add-player dialogs are drawn by the page itself, since they hold text fields.
    private var modal: PlayerModal? = null
    private var addList = 0
    private var banDuration = 0
    private var addRequestId: String? = null
    private var modalError: String? = null
    private var notice: String? = null
    private var noticeUntil = 0L
    private val nameField by lazy {
        VenusTextField(UiRuntime.font(), width = 100, placeholder = "Player name").also { it.editBox.setMaxLength(32) }
    }
    private val reasonField by lazy { VenusTextField(UiRuntime.font(), width = 100, placeholder = "Reason (optional)") }
    private val addListThumb = SegmentThumb()
    private val durationThumb = SegmentThumb()
    private var font: Font? = null
    private var searchField: VenusSearchField? = null
    private var list: VenusList? = null
    private var query: String = ""
    private var filter: PlayerFilter = PlayerFilter.ALL
    private var selectedUuid: String? = null
    private var pendingAction: String? = null
    private var pendingRequestId: String? = null
    private var requestedList = false
    private var actionButtonBounds: List<Pair<Bounds, PlayerAction>> = emptyList()
    private var backBounds: Bounds = Bounds(0, 0, 0, 0)

    // The profile body scrolls when its tiles and actions outgrow the card (compact windows).
    private var detailBody: Bounds = Bounds(0, 0, 0, 0)
    private var detailScroll = 0
    private var detailContentHeight = 0
    private val hovers = HoverSet()
    private val filterThumb = SegmentThumb()

    internal fun currentUiState(): PlayersUiState =
        PlayersUiState(
            query = query,
            filter = filter,
            selectedUuid = selectedUuid,
            pendingAction = pendingAction,
            pendingRequestId = pendingRequestId,
            requestedList = requestedList,
            visiblePlayerUuids = filteredPlayers().map { it.uuid },
            modalOpen = modal != null,
        )

    internal fun setFilterForTest(value: PlayerFilter) {
        filter = value
    }

    private fun inner(): Bounds = contentBounds.inset(VenusDimensions.CONTENT_PADDING)

    private fun historyOn(): Boolean = historySupported()

    /** The filters on offer; Whitelist and Operators need the server's player history. */
    private fun filters(): List<PlayerFilter> = PlayerFilter.entries.filter { !it.needsHistory || historyOn() }

    private fun filterLabels(): List<String> = filters().map { it.label }

    private fun addLabel(inner: Bounds): String = if (inner.width < COMPACT_HEADER_WIDTH) "Add" else "Add player"

    private fun addBounds(inner: Bounds): Bounds {
        val w = (font ?: UiRuntime.font()).width(addLabel(inner)) + 22
        return Bounds(inner.right - w, inner.y, w, HEADER_HEIGHT)
    }

    private fun filterBounds(inner: Bounds): Bounds {
        val w = VenusControls.segmentedWidth(font ?: UiRuntime.font(), filterLabels())
        // With history the filters get their own row so six of them still fit a narrow panel.
        if (historyOn()) return Bounds(inner.x, inner.y + HEADER_HEIGHT + VenusSpacing.SM, minOf(w, inner.width), HEADER_HEIGHT)
        return Bounds(inner.right - w, inner.y, w, HEADER_HEIGHT)
    }

    private fun headerHeight(): Int = if (historyOn()) HEADER_HEIGHT * 2 + VenusSpacing.SM else HEADER_HEIGHT

    override fun layout(contentBounds: Bounds) {
        this.contentBounds = contentBounds
        val inner = inner()
        val searchRight = if (historyOn()) addBounds(inner).x else filterBounds(inner).x
        val searchW = minOf(260, searchRight - inner.x - VenusSpacing.LG).coerceAtLeast(80)
        searchField?.layout(Bounds(inner.x, inner.y, searchW, HEADER_HEIGHT))

        val savedScroll = list?.scrollOffset ?: 0
        val listTop = inner.y + headerHeight() + VenusSpacing.MD
        list =
            VenusList(
                Bounds(inner.x, listTop, inner.width, inner.bottom - listTop),
                rowHeight = VenusDimensions.ROW_HEIGHT + 4,
            )
        list?.scrollOffset = savedScroll
    }

    enum class PlayerFilter(
        val label: String,
        val needsHistory: Boolean = false,
    ) {
        ALL("All"),
        ONLINE("Online"),
        OFFLINE("Offline"),
        WHITELIST("Whitelist", needsHistory = true),
        OPERATORS("Operators", needsHistory = true),
        BANNED("Banned"),
    }

    private enum class PlayerModal { ADD, BAN }

    fun widgets(): List<AbstractWidget> = listOfNotNull(searchField()?.editBox(), nameField.editBox, reasonField.editBox)

    /** Escape closes the dialog before it closes the panel. Returns whether there was one to close. */
    fun dismissModal(): Boolean {
        if (modal == null) return false
        closeModal()
        return true
    }

    /** Enter in a dialog's text field submits it. */
    fun keyPressed(
        key: Int,
        scanCode: Int,
        modifiers: Int,
    ): Boolean {
        if (modal == null || (key != InputConstants.KEY_RETURN && key != InputConstants.KEY_NUMPADENTER)) return false
        submitModal()
        return true
    }

    private fun closeModal() {
        modal = null
        addRequestId = null
        modalError = null
        if (nameField.isFocused) nameField.setFocused(false)
        if (reasonField.isFocused) reasonField.setFocused(false)
        hideModalFields()
    }

    private fun hideModalFields() {
        nameField.setVisible(false)
        reasonField.setVisible(false)
    }

    fun searchField(): VenusSearchField? {
        if (searchField == null) {
            searchField =
                VenusSearchField(
                    font ?: UiRuntime.font(),
                    0,
                    0,
                    100,
                    placeholder = "Search players...",
                ) { q ->
                    query = q
                }
        }
        return searchField
    }

    override fun onEnter() {
        searchField?.setVisible(selectedUuid == null)
        if (SessionState.sessionActive && !requestedList) {
            requestPlayerList()
            requestedList = true
        }
    }

    fun selectAndNavigate(uuid: String) {
        selectedUuid = uuid
        detailScroll = 0
        SessionState.clearPlayerDetailError()
        requestPlayerDetail(uuid)
    }

    override fun onLeave() {
        searchField?.setVisible(false)
        hideModalFields()
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        this.font = font
        val inner = inner()
        // A dialog on top takes the pointer: the page under it shows no hover.
        val mx = if (modal != null) -1 else mouseX
        val my = if (modal != null) -1 else mouseY

        if (selectedUuid != null) {
            searchField?.setVisible(false)
            renderDetail(g, font, inner, mx, my)
        } else {
            renderList(g, font, inner, mx, my)
        }
        renderModal(g, font, mouseX, mouseY)
    }

    private fun renderList(
        g: GuiGraphicsExtractor,
        font: Font,
        inner: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        searchField?.setVisible(modal == null)
        searchField?.render(g, mouseX, mouseY)

        val labels = filterLabels()
        val filterBounds = filterBounds(inner)
        VenusControls.segmented(
            g,
            font,
            filterBounds,
            labels,
            filters().indexOf(filter).coerceAtLeast(0),
            filterThumb,
            hovers,
            mouseX,
            mouseY,
        )
        if (historyOn()) {
            val add = addBounds(inner)
            VenusControls.button(
                g,
                font,
                add,
                addLabel(inner),
                hovers.value("add", add.contains(mouseX, mouseY)),
                VenusControls.Style.PRIMARY,
            )
            val text = notice?.takeIf { System.currentTimeMillis() < noticeUntil }
            if (text != null) {
                val x = filterBounds.right + VenusSpacing.MD
                if (inner.right - x >
                    40
                ) {
                    VenusDraw.textTruncated(g, font, text, x, filterBounds.y + 7, inner.right - x, VenusTheme.TEXT_MUTED)
                }
            }
        }

        val list = this.list ?: return
        val players = filteredPlayers()

        if (!SessionState.sessionActive) {
            VenusDraw.card(g, list.bounds, VenusTheme.SURFACE, VenusTheme.BORDER)
            VenusEmptyState(list.bounds)
                .apply {
                    icon = "access"
                    message = "Authenticate to load players"
                    subtext = "Your session is not active yet"
                }.render(g, font)
            return
        }

        val scrollbar = scrollbarForList(list) { players.size }
        val emptyText =
            when {
                players.isNotEmpty() -> null
                SessionState.playerListError != null -> SessionState.playerListError
                query.isBlank() -> "No players here yet"
                else -> "No players match \"$query\""
            }
        list.render(g, mouseX, mouseY, players.size, scrollbar, emptyText) { index, rb, hovered ->
            val p = players[index]
            VenusPlayerRow(rb.inset(0, 1), p.displayName, p.uuid, p.online, p.operator)
                .render(g, font, hovered, false, showPlayerHeads())
        }
    }

    private fun filteredPlayers(): List<PlayerSummaryPacket> {
        val list = SessionState.latestPlayerList ?: return emptyList()
        val seen = HashSet<String>()
        val all = (list.onlinePlayers + list.whitelistedPlayers + list.blockedPlayers + list.knownPlayers).filter { seen.add(it.uuid) }
        val byFilter =
            when (filter) {
                PlayerFilter.ALL -> all
                PlayerFilter.ONLINE -> all.filter { it.online }
                PlayerFilter.OFFLINE -> all.filter { !it.online }
                PlayerFilter.WHITELIST -> all.filter { it.whitelisted }
                PlayerFilter.OPERATORS -> all.filter { it.operator }
                PlayerFilter.BANNED -> list.blockedPlayers
            }
        return SearchFilter.apply(byFilter, query) { it.displayName }
    }

    private fun renderDetail(
        g: GuiGraphicsExtractor,
        font: Font,
        inner: Bounds,
        mouseX: Int,
        mouseY: Int,
    ) {
        val uuid = selectedUuid ?: return
        val list = SessionState.latestPlayerList
        val summary =
            list?.onlinePlayers?.find { it.uuid == uuid }
                ?: list?.whitelistedPlayers?.find { it.uuid == uuid }
                ?: list?.blockedPlayers?.find { it.uuid == uuid }
                ?: list?.knownPlayers?.find { it.uuid == uuid }
        val detail = SessionState.latestPlayerDetail?.takeIf { it.uuid == uuid }

        VenusDraw.glassCard(g, inner, VenusTheme.SURFACE, VenusTheme.BORDER)

        // Hero: soft accent wash, large avatar, name and identity chips.
        if (VenusEffects.glow) {
            VenusDraw.roundGradient(
                g,
                Bounds(inner.x + 1, inner.y + 1, inner.width - 2, HERO_HEIGHT),
                VenusDraw.withAlpha(VenusTheme.ACCENT_2, 0.08f),
                VenusDraw.withAlpha(VenusTheme.ACCENT_2, 0f),
                VenusTheme.RADIUS - 1,
            )
        }
        backBounds = Bounds(inner.right - 12 - BACK_WIDTH, inner.y + 12, BACK_WIDTH, VenusDimensions.BUTTON_HEIGHT)
        VenusControls.button(
            g,
            font,
            backBounds,
            "Back",
            hovers.value("back", backBounds.contains(mouseX, mouseY)),
            VenusControls.Style.GHOST,
            icon = "back",
        )

        val headX = inner.x + 14
        val headY = inner.y + 14
        VenusDraw.shadow(g, Bounds(headX, headY, 32, 32), spread = 5, strength = 0.4f, radius = 8, offsetY = 2)
        VenusPlayerHead(headX, headY, uuid, 32).render(g, showPlayerHeads())
        val name = summary?.displayName ?: detail?.displayName ?: "Unknown"
        val textX = headX + 44
        VenusDraw.scaledText(g, font, name, textX, headY + 1, 1.5f, VenusTheme.TEXT)
        VenusDraw.textTruncated(g, font, uuid, textX, headY + 17, backBounds.x - textX - 8, VenusTheme.TEXT_DISABLED)

        var chipX = textX
        val chipY = headY + 30
        val online = detail?.online ?: summary?.online ?: false
        chipX +=
            VenusDraw.chip(
                g,
                font,
                if (online) "Online" else "Offline",
                chipX,
                chipY,
                if (online) VenusTheme.SUCCESS else VenusTheme.TEXT_MUTED,
            ) +
            4
        if (detail?.operator == true ||
            summary?.operator == true
        ) {
            chipX += VenusDraw.chip(g, font, "Operator", chipX, chipY, VenusTheme.ACCENT) + 4
        }
        if (detail?.whitelisted == true ||
            summary?.whitelisted == true
        ) {
            chipX += VenusDraw.chip(g, font, "Whitelisted", chipX, chipY, VenusTheme.ACCENT_2) + 4
        }
        if (detail?.blocked == true || summary?.blocked == true) VenusDraw.chip(g, font, "Banned", chipX, chipY, VenusTheme.DANGER)

        // Resolve pending action
        if (SessionState.latestPlayerActionResult?.requestId == pendingRequestId) {
            pendingAction = null
            pendingRequestId = null
        }

        val body = Bounds(inner.x + 14, inner.y + HERO_HEIGHT + 6, inner.width - 28, inner.height - HERO_HEIGHT - 20)
        VenusDraw.fadedSeparator(g, inner.x + 8, body.y - 6, inner.width - 16)
        if (detail == null) {
            VenusEmptyState(body)
                .apply {
                    icon = "players"
                    message = SessionState.playerDetailError ?: "Loading details..."
                }.render(g, font)
            actionButtonBounds = emptyList()
            return
        }

        detailBody = body
        detailScroll = detailScroll.coerceIn(0, (detailContentHeight - body.height).coerceAtLeast(0))
        // Clip with a little slack so tile outlines at the edges are not shaved off.
        ScissorStack.with(g, body.x - 2, body.y - 2, body.width + 4, body.height + 4) {
            renderDetailFields(g, font, body.translate(0, -detailScroll), detail, mouseX, mouseY)
        }
    }

    private fun renderDetailFields(
        g: GuiGraphicsExtractor,
        font: Font,
        body: Bounds,
        detail: dev.ilgax.venus.protocol.PlayerDetail,
        mouseX: Int,
        mouseY: Int,
    ) {
        data class Tile(
            val label: String,
            val value: String,
            val meter: Float? = null,
            val meterColor: Int = VenusTheme.ACCENT,
        )

        val tiles =
            buildList {
                add(Tile("Game Mode", (detail.gameMode ?: "Unknown").replaceFirstChar { it.uppercase() }))
                if (detail.online) {
                    val health = detail.health ?: 0.0
                    val maxHealth = (detail.maxHealth ?: 20.0).coerceAtLeast(1.0)
                    add(
                        Tile(
                            "Health",
                            "${String.format("%.1f", health)} / ${String.format("%.1f", maxHealth)}",
                            (health / maxHealth).toFloat(),
                            VenusTheme.DANGER,
                        ),
                    )
                    val food = detail.foodLevel ?: 20
                    add(Tile("Food", "$food / 20", food / 20f, VenusTheme.WARNING))
                    add(Tile("Level", "${detail.level ?: 0}"))
                    add(Tile("World", detail.world ?: "Unknown"))
                    if (detail.x != null && detail.y != null && detail.z != null) {
                        add(Tile("Position", "${detail.x!!.toInt()}, ${detail.y!!.toInt()}, ${detail.z!!.toInt()}"))
                    }
                }
                add(Tile("Whitelisted", if (detail.whitelisted) "Yes" else "No"))
                add(Tile("Banned", if (detail.blocked) "Yes" else "No"))
                if (historyOn()) {
                    val now = System.currentTimeMillis()
                    add(Tile("Operator", if (detail.operator) "Yes" else "No"))
                    detail.firstSeen?.let { add(Tile("First Seen", PlayerTimes.ago(now, it))) }
                    if (detail.online) {
                        add(Tile("Last Seen", "Now"))
                    } else {
                        detail.lastSeen?.let { add(Tile("Last Seen", PlayerTimes.ago(now, it))) }
                    }
                    detail.playtimeSeconds?.let { add(Tile("Playtime", PlayerTimes.duration(it))) }
                    if (detail.pastNames.isNotEmpty()) add(Tile("Past Names", detail.pastNames.joinToString(", ")))
                    if (detail.blocked) {
                        add(Tile("Ban Reason", detail.banReason ?: "None given"))
                        detail.banSource?.let { add(Tile("Banned By", it)) }
                        detail.banCreated?.let { add(Tile("Banned", PlayerTimes.ago(now, it))) }
                        add(Tile("Ban Expires", detail.banExpires?.let { PlayerTimes.until(now, it) } ?: "Never"))
                    }
                }
            }

        val columns = if (body.width >= 420) 3 else 2
        val gap = VenusSpacing.SM
        val tileW = (body.width - gap * (columns - 1)) / columns
        val tileH = font.lineHeight * 2 + 14
        tiles.forEachIndexed { i, tile ->
            val tb = Bounds(body.x + (i % columns) * (tileW + gap), body.y + (i / columns) * (tileH + gap), tileW, tileH)
            VenusDraw.card(g, tb, VenusDraw.withAlpha(VenusTheme.RAISED, 0.6f), VenusTheme.BORDER)
            VenusDraw.eyebrow(g, font, tile.label, tb.x + 8, tb.y + 6, VenusTheme.TEXT_DISABLED)
            VenusDraw.textTruncated(g, font, tile.value, tb.x + 8, tb.y + 8 + font.lineHeight, tb.width - 16, VenusTheme.TEXT)
            if (tile.meter != null) {
                VenusDraw.progressBar(g, Bounds(tb.x + 8, tb.bottom - 4, tb.width - 16, 2), tile.meter, tile.meterColor)
            }
        }
        val rows = (tiles.size + columns - 1) / columns
        val actionsBottom = renderActionButtons(g, font, body, detail, body.y + rows * (tileH + gap) + 6, mouseX, mouseY)
        detailContentHeight = actionsBottom - body.y
    }

    private fun renderActionButtons(
        g: GuiGraphicsExtractor,
        font: Font,
        body: Bounds,
        detail: dev.ilgax.venus.protocol.PlayerDetail,
        startY: Int,
        mouseX: Int,
        mouseY: Int,
    ): Int {
        val actions = availableActions(detail)
        VenusDraw.eyebrow(g, font, "Actions", body.x, startY, VenusTheme.TEXT_MUTED)
        val y = startY + font.lineHeight + 6
        // Wrap onto extra rows rather than squeezing labels like "Unwhitelist" past legibility.
        val gap = VenusSpacing.SM
        val perRow = ((body.width + gap) / (MIN_ACTION_WIDTH + gap)).coerceIn(1, actions.size)
        val btnW = ((body.width - (perRow - 1) * gap) / perRow).coerceAtMost(120)
        val btnH = VenusDimensions.BUTTON_HEIGHT + 2
        val boundsList = mutableListOf<Pair<Bounds, PlayerAction>>()
        actions.forEachIndexed { i, action ->
            val x = body.x + (i % perRow) * (btnW + gap)
            val bounds = Bounds(x, y + (i / perRow) * (btnH + gap), btnW, btnH)
            boundsList.add(bounds to action)
            val isPending = action.id == pendingAction
            val hovered = bounds.contains(mouseX, mouseY) && detailBody.contains(mouseX, mouseY) && !isPending
            VenusControls.button(
                g,
                font,
                bounds,
                if (isPending) "..." else action.label,
                hovers.value("action:${action.id}", hovered),
                if (action.danger) VenusControls.Style.DANGER else VenusControls.Style.SECONDARY,
                enabled = pendingRequestId == null || isPending,
            )
        }
        actionButtonBounds = boundsList
        val buttonRows = (actions.size + perRow - 1) / perRow
        return y + buttonRows * (btnH + gap) - gap
    }

    private data class PlayerAction(
        val id: String,
        val label: String,
        val danger: Boolean = false,
    )

    private fun availableActions(detail: dev.ilgax.venus.protocol.PlayerDetail): List<PlayerAction> =
        buildList {
            if (detail.online) {
                add(PlayerAction("heal", "Heal"))
                add(PlayerAction("feed", "Feed"))
                add(PlayerAction("teleport_admin_to_player", "Teleport"))
                if (historyOn()) add(PlayerAction("kick", "Kick", danger = true))
            }
            add(PlayerAction("set_whitelisted", if (detail.whitelisted) "Unwhitelist" else "Whitelist"))
            if (historyOn()) add(PlayerAction("set_operator", if (detail.operator) "Deop" else "Op"))
            add(PlayerAction("set_blocked", if (detail.blocked) "Unban" else "Ban", danger = true))
        }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        if (modal != null) return true
        if (selectedUuid != null) {
            if (!detailBody.contains(mouseX.toInt(), mouseY.toInt())) return false
            val max = (detailContentHeight - detailBody.height).coerceAtLeast(0)
            detailScroll = (detailScroll - (scrollY * DETAIL_SCROLL_STEP).toInt()).coerceIn(0, max)
            return true
        }
        val list = this.list ?: return false
        val players = filteredPlayers()
        if (list.bounds.contains(mouseX.toInt(), mouseY.toInt())) {
            list.scroll(-scrollY.toInt() * VenusDimensions.SCROLL_LINES, players.size)
            return true
        }
        return false
    }

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false
        if (modal != null) return modalClicked(mouseX.toInt(), mouseY.toInt())
        val inner = inner()

        if (selectedUuid != null) {
            if (backBounds.contains(mouseX, mouseY)) {
                selectedUuid = null
                pendingAction = null
                pendingRequestId = null
                actionButtonBounds = emptyList()
                return true
            }
            val uuid = selectedUuid!!
            val detail = SessionState.latestPlayerDetail
            if (detail != null && detail.uuid == uuid && pendingRequestId == null && detailBody.contains(mouseX, mouseY)) {
                for ((bounds, action) in actionButtonBounds) {
                    if (bounds.contains(mouseX, mouseY)) {
                        val value =
                            when (action.id) {
                                "set_whitelisted" -> !detail.whitelisted
                                "set_blocked" -> !detail.blocked
                                "set_operator" -> !detail.operator
                                else -> null
                            }
                        val send = {
                            pendingRequestId = sendPlayerAction(uuid, action.id, value)
                            pendingAction = action.id
                        }
                        if (action.id == "set_blocked" && value == true && historyOn()) {
                            // A ban asks for a reason and a length first.
                            openModal(PlayerModal.BAN)
                        } else if (action.id == "set_blocked" && value == true) {
                            // Banning kicks the player straight away, so ask first; everything else is easy to undo.
                            confirm("Ban ${detail.name}?", "They will be kicked and blocked from joining until unbanned.", send)
                        } else if (action.id == "kick") {
                            confirm("Kick ${detail.name}?", "They are disconnected now and can rejoin straight away.", send)
                        } else {
                            send()
                        }
                        return true
                    }
                }
            }
            return false
        }

        if (historyOn() && addBounds(inner).contains(mouseX, mouseY)) {
            openModal(PlayerModal.ADD)
            return true
        }

        // Filter clicks
        val segments = VenusControls.segmentBounds(font ?: UiRuntime.font(), filterBounds(inner), filterLabels())
        segments.forEachIndexed { i, b ->
            if (b.contains(mouseX, mouseY)) {
                filter = filters()[i]
                return true
            }
        }

        val list = this.list ?: return false
        val players = filteredPlayers()
        val idx = list.hitTest(mouseX.toInt(), mouseY.toInt(), players.size)
        if (idx >= 0) {
            selectedUuid = players[idx].uuid
            detailScroll = 0
            SessionState.clearPlayerDetailError()
            requestPlayerDetail(players[idx].uuid)
            return true
        }
        return false
    }

    private fun openModal(kind: PlayerModal) {
        modal = kind
        modalError = null
        addRequestId = null
        banDuration = 0
        reasonField.clear()
        if (kind == PlayerModal.ADD) {
            addList = 0
            nameField.clear()
        }
    }

    private class ModalLayout(
        val card: Bounds,
        val titleY: Int,
        val nameLabelY: Int,
        val name: Bounds?,
        val list: Bounds?,
        val reasonLabelY: Int,
        val reason: Bounds?,
        val durationLabelY: Int,
        val duration: Bounds?,
        val errorY: Int,
        val cancel: Bounds,
        val confirm: Bounds,
    )

    private fun showsReason(): Boolean = modal == PlayerModal.BAN || (modal == PlayerModal.ADD && ADD_LISTS[addList].first == "ban")

    private fun modalLayout(font: Font): ModalLayout {
        val w = minOf(MODAL_WIDTH, contentBounds.width - 16).coerceAtLeast(160)
        val innerW = w - MODAL_PAD * 2
        val line = font.lineHeight
        val inputH = VenusDimensions.INPUT_HEIGHT
        val buttonH = VenusDimensions.BUTTON_HEIGHT + 2
        var y = MODAL_PAD
        val titleY = y
        y += line + 12
        var nameLabelY = 0
        var name: Bounds? = null
        var list: Bounds? = null
        if (modal == PlayerModal.ADD) {
            nameLabelY = y
            name = Bounds(MODAL_PAD, y + line + 3, innerW, inputH)
            y += line + 3 + inputH + 8
            val segW = minOf(innerW, VenusControls.segmentedWidth(font, ADD_LISTS.map { it.second }))
            list = Bounds(MODAL_PAD, y, segW, HEADER_HEIGHT)
            y += HEADER_HEIGHT + 8
        }
        var reasonLabelY = 0
        var reason: Bounds? = null
        if (showsReason()) {
            reasonLabelY = y
            reason = Bounds(MODAL_PAD, y + line + 3, innerW, inputH)
            y += line + 3 + inputH + 8
        }
        var durationLabelY = 0
        var duration: Bounds? = null
        if (modal == PlayerModal.BAN) {
            durationLabelY = y
            duration = Bounds(MODAL_PAD, y + line + 3, innerW, HEADER_HEIGHT)
            y += line + 3 + HEADER_HEIGHT + 8
        }
        val errorY = y
        y += line + 6
        val confirmLabel = if (modal == PlayerModal.BAN) "Ban" else "Add"
        val confirmW = font.width(confirmLabel) + 28
        val cancelW = font.width("Cancel") + 28
        val confirm = Bounds(w - MODAL_PAD - confirmW, y, confirmW, buttonH)
        val cancel = Bounds(confirm.x - 6 - cancelW, y, cancelW, buttonH)
        y += buttonH + MODAL_PAD
        val card = Bounds(contentBounds.centerX - w / 2, (contentBounds.centerY - y / 2).coerceAtLeast(contentBounds.y), w, y)

        fun Bounds?.at(): Bounds? = this?.translate(card.x, card.y)
        return ModalLayout(
            card,
            card.y + titleY,
            card.y + nameLabelY,
            name.at(),
            list.at(),
            card.y + reasonLabelY,
            reason.at(),
            card.y + durationLabelY,
            duration.at(),
            card.y + errorY,
            cancel.translate(card.x, card.y),
            confirm.translate(card.x, card.y),
        )
    }

    private fun renderModal(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
    ) {
        val kind = modal
        if (kind == null) {
            hideModalFields()
            return
        }
        resolveAdd()
        if (modal == null) {
            hideModalFields()
            return
        }
        val layout = modalLayout(font)
        VenusDraw.rect(g, contentBounds, VenusTheme.MODAL_SCRIM)
        VenusDraw.glassCard(g, layout.card, VenusTheme.WINDOW, VenusTheme.BORDER_BRIGHT)
        val x = layout.card.x + MODAL_PAD
        val title =
            if (kind == PlayerModal.ADD) {
                "Add player"
            } else {
                "Ban ${SessionState.latestPlayerDetail?.takeIf { it.uuid == selectedUuid }?.name ?: "player"}"
            }
        VenusDraw.eyebrow(g, font, title, x, layout.titleY, VenusTheme.TEXT)

        fun textField(
            label: String,
            labelY: Int,
            input: VenusTextField,
            bounds: Bounds?,
        ) {
            if (bounds == null) {
                input.setVisible(false)
                return
            }
            VenusDraw.text(g, font, label, x, labelY, VenusTheme.TEXT_MUTED)
            if (input.bounds != bounds) input.layout(bounds)
            input.setVisible(true)
            input.renderBackground(g, mouseX, mouseY)
        }
        textField("Name", layout.nameLabelY, nameField, layout.name)
        textField("Reason (optional)", layout.reasonLabelY, reasonField, layout.reason)

        layout.list?.let {
            VenusControls.segmented(g, font, it, ADD_LISTS.map { l -> l.second }, addList, addListThumb, hovers, mouseX, mouseY)
        }
        layout.duration?.let {
            VenusDraw.text(g, font, "Length", x, layout.durationLabelY, VenusTheme.TEXT_MUTED)
            VenusControls.segmented(g, font, it, BAN_DURATIONS.map { d -> d.first }, banDuration, durationThumb, hovers, mouseX, mouseY)
        }
        val error = modalError
        if (error != null) {
            VenusDraw.textTruncated(g, font, error, x, layout.errorY, layout.card.width - MODAL_PAD * 2, VenusTheme.DANGER)
        }

        val pending = addRequestId != null
        VenusControls.button(
            g,
            font,
            layout.cancel,
            "Cancel",
            hovers.value("modal:cancel", layout.cancel.contains(mouseX, mouseY)),
            VenusControls.Style.GHOST,
        )
        VenusControls.button(
            g,
            font,
            layout.confirm,
            if (pending) {
                "..."
            } else if (kind == PlayerModal.BAN) {
                "Ban"
            } else {
                "Add"
            },
            hovers.value("modal:confirm", layout.confirm.contains(mouseX, mouseY) && !pending),
            if (kind == PlayerModal.BAN) VenusControls.Style.DANGER else VenusControls.Style.PRIMARY,
            enabled = !pending,
        )
    }

    /** Closes the add-player dialog once the server has answered, or shows why it refused. */
    private fun resolveAdd() {
        val id = addRequestId ?: return
        val result = SessionState.latestPlayerActionResult?.takeIf { it.requestId == id } ?: return
        addRequestId = null
        if (result.success) {
            notice = result.message
            noticeUntil = System.currentTimeMillis() + NOTICE_MS
            nameField.clear()
            closeModal()
        } else {
            modalError = result.message
        }
    }

    private fun modalClicked(
        mouseX: Int,
        mouseY: Int,
    ): Boolean {
        val font = font ?: UiRuntime.font()
        val layout = modalLayout(font)
        if (modal == null) return false
        // Text fields take the click themselves (the screen focuses them).
        if (layout.name?.contains(mouseX, mouseY) == true || layout.reason?.contains(mouseX, mouseY) == true) return false
        if (layout.cancel.contains(mouseX, mouseY)) {
            closeModal()
            return true
        }
        if (layout.confirm.contains(mouseX, mouseY)) {
            submitModal()
            return true
        }
        layout.list?.let { bounds ->
            VenusControls.segmentBounds(font, bounds, ADD_LISTS.map { it.second }).forEachIndexed { i, b ->
                if (b.contains(mouseX, mouseY)) {
                    addList = i
                    modalError = null
                    return true
                }
            }
        }
        layout.duration?.let { bounds ->
            VenusControls.segmentBounds(font, bounds, BAN_DURATIONS.map { it.first }).forEachIndexed { i, b ->
                if (b.contains(mouseX, mouseY)) {
                    banDuration = i
                    return true
                }
            }
        }
        return true
    }

    private fun submitModal() {
        when (modal) {
            PlayerModal.ADD -> {
                if (addRequestId != null) return
                val name = nameField.value.trim()
                if (name.isEmpty()) {
                    modalError = "Enter a player name."
                    return
                }
                if (!PLAYER_NAME.matches(name)) {
                    modalError = "That isn't a valid player name."
                    return
                }
                val list = ADD_LISTS[addList].first
                val reason = if (list == "ban") reasonField.value.trim().ifEmpty { null } else null
                modalError = null
                addRequestId = sendPlayerAdd(name, list, reason).ifBlank { null }
            }
            PlayerModal.BAN -> {
                val uuid = selectedUuid ?: return
                if (pendingRequestId != null) return
                val reason = reasonField.value.trim().ifEmpty { null }
                val minutes = BAN_DURATIONS[banDuration].second
                val value =
                    buildJsonObject {
                        put("banned", true)
                        if (reason != null) put("reason", reason)
                        if (minutes != null) put("duration_minutes", minutes)
                    }
                pendingRequestId = sendPlayerAction(uuid, "set_blocked", value)
                pendingAction = "set_blocked"
                closeModal()
            }
            null -> Unit
        }
    }

    private companion object {
        const val MODAL_WIDTH = 300
        const val MODAL_PAD = 14
        const val COMPACT_HEADER_WIDTH = 300
        const val NOTICE_MS = 5000L
        val PLAYER_NAME = Regex("[A-Za-z0-9_.\\-]{1,32}")
        val ADD_LISTS = listOf("whitelist" to "Whitelist", "ban" to "Ban", "operator" to "Operator")
        val BAN_DURATIONS =
            listOf<Pair<String, Long?>>("Forever" to null, "1 hour" to 60L, "1 day" to 1440L, "7 days" to 10_080L, "30 days" to 43_200L)
        const val HEADER_HEIGHT = 22
        const val HERO_HEIGHT = 60
        const val BACK_WIDTH = 64
        const val MIN_ACTION_WIDTH = 64
        const val DETAIL_SCROLL_STEP = 12
    }
}

internal data class PlayersUiState(
    val query: String,
    val filter: PlayersPage.PlayerFilter,
    val selectedUuid: String?,
    val pendingAction: String?,
    val pendingRequestId: String?,
    val requestedList: Boolean,
    val visiblePlayerUuids: List<String>,
    val modalOpen: Boolean = false,
)
