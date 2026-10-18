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
import dev.ilgax.venus.client.ui.widget.scrollbarForList
import dev.ilgax.venus.protocol.PlayerSummaryPacket
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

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
) : VenusPageContract {
    private var contentBounds: Bounds = Bounds(0, 0, 0, 0)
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
        )

    private fun inner(): Bounds = contentBounds.inset(VenusDimensions.CONTENT_PADDING)

    private fun filterBounds(inner: Bounds): Bounds {
        val labels = PlayerFilter.entries.map { it.label }
        val w = VenusControls.segmentedWidth(font ?: UiRuntime.font(), labels)
        return Bounds(inner.right - w, inner.y, w, HEADER_HEIGHT)
    }

    override fun layout(contentBounds: Bounds) {
        this.contentBounds = contentBounds
        val inner = inner()
        val filter = filterBounds(inner)
        val searchW = minOf(260, filter.x - inner.x - VenusSpacing.LG).coerceAtLeast(80)
        searchField?.layout(Bounds(inner.x, inner.y, searchW, HEADER_HEIGHT))

        val savedScroll = list?.scrollOffset ?: 0
        val listTop = inner.y + HEADER_HEIGHT + VenusSpacing.MD
        list =
            VenusList(
                Bounds(inner.x, listTop, inner.width, inner.bottom - listTop),
                rowHeight = VenusDimensions.ROW_HEIGHT + 4,
            )
        list?.scrollOffset = savedScroll
    }

    enum class PlayerFilter(
        val label: String,
    ) {
        ALL("All"),
        ONLINE("Online"),
        OFFLINE("Offline"),
        BANNED("Banned"),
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

        if (selectedUuid != null) {
            searchField?.setVisible(false)
            renderDetail(g, font, inner, mouseX, mouseY)
            return
        }
        searchField?.setVisible(true)
        searchField?.render(g, mouseX, mouseY)

        VenusControls.segmented(
            g,
            font,
            filterBounds(inner),
            PlayerFilter.entries.map { it.label },
            filter.ordinal,
            filterThumb,
            hovers,
            mouseX,
            mouseY,
        )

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
        val onlineUuids = list.onlinePlayers.mapTo(HashSet()) { it.uuid }
        val whitelistUuids = list.whitelistedPlayers.mapTo(HashSet()) { it.uuid }
        val all =
            list.onlinePlayers + list.whitelistedPlayers.filter { it.uuid !in onlineUuids } +
                list.blockedPlayers.filter { it.uuid !in onlineUuids && it.uuid !in whitelistUuids }
        val byFilter =
            when (filter) {
                PlayerFilter.ALL -> all
                PlayerFilter.ONLINE -> all.filter { it.online }
                PlayerFilter.OFFLINE -> all.filter { !it.online }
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
            }
            add(PlayerAction("set_whitelisted", if (detail.whitelisted) "Unwhitelist" else "Whitelist"))
            add(PlayerAction("set_blocked", if (detail.blocked) "Unban" else "Ban", danger = true))
        }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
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
                        // Banning kicks the player straight away, so ask first; everything else is easy to undo.
                        if (action.id == "set_blocked" && value == true) {
                            confirm("Ban ${detail.name}?", "They will be kicked and blocked from joining until unbanned.", send)
                        } else {
                            send()
                        }
                        return true
                    }
                }
            }
            return false
        }

        // Filter clicks
        val segments =
            VenusControls.segmentBounds(font ?: UiRuntime.font(), filterBounds(inner), PlayerFilter.entries.map { it.label })
        segments.forEachIndexed { i, b ->
            if (b.contains(mouseX, mouseY)) {
                filter = PlayerFilter.entries[i]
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

    private companion object {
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
)
