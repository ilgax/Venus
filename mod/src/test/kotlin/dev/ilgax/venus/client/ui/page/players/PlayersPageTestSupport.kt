package dev.ilgax.venus.client.ui.page.players

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.WithMenu
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerDetail
import dev.ilgax.venus.protocol.PlayerListPacket
import dev.ilgax.venus.protocol.PlayerSummaryPacket

/** A session whose values the test sets directly. */
class FakeSession : PlayersSession {
    override var active = true
    override var playerList: PlayerListPacket? = null
    override var playerDetail: PlayerDetail? = null
    override var playerListError: String? = null
    override var playerDetailError: String? = null
    override var actionResult: PlayerActionResultPacket? = null
    var detailErrorsCleared = 0

    override fun clearDetailError() {
        playerDetailError = null
        detailErrorsCleared++
    }
}

fun summary(
    uuid: String,
    name: String,
    online: Boolean = false,
    operator: Boolean = false,
    whitelisted: Boolean = false,
    blocked: Boolean = false,
) = PlayerSummaryPacket(uuid, name, name, online, operator, whitelisted, blocked)

fun playerList(): PlayerListPacket =
    PlayerListPacket(
        type = "player_list",
        requestId = "r",
        onlineCount = 2,
        maxPlayers = 20,
        onlinePlayers = listOf(summary("u1", "Alice", online = true), summary("u2", "Bob", online = true)),
        whitelistedPlayers = listOf(summary("u1", "Alice", online = true), summary("u3", "Carol", whitelisted = true)),
        blockedPlayers = listOf(summary("u4", "Dave", blocked = true)),
        knownPlayers = listOf(summary("u5", "Erin", operator = true)),
    )

fun actionResult(
    requestId: String,
    success: Boolean = true,
    message: String = "ok",
) = PlayerActionResultPacket("player_action_result", requestId, "u1", "x", success, message)

/**
 * The real Players page content on a [ComposeHost] with a fixed-width font, driven by a fake
 * session. Clicks go through the host's input dispatcher like the game's would.
 */
class PlayersHarness(
    history: Boolean = true,
    width: Int = 600,
    height: Int = 400,
) {
    val session = FakeSession()
    val actions = mutableListOf<Triple<String, String, Any?>>()
    val adds = mutableListOf<Triple<String, String, String?>>()
    val detailRequests = mutableListOf<String>()
    val confirms = mutableListOf<String>()
    var listRequests = 0
    var now = 10_000_000_000L
    var historyOn = history

    /** What the confirm callback does with the action; null runs it at once. */
    var confirmHook: ((() -> Unit) -> Unit)? = null

    val state =
        PlayersState(
            session = session,
            requestPlayerList = { listRequests++ },
            requestPlayerDetail = { detailRequests += it },
            sendPlayerAction = { uuid, action, value ->
                actions += Triple(uuid, action, value)
                "action-${actions.size}"
            },
            confirm = { title, _, action ->
                confirms += title
                confirmHook?.invoke(action) ?: action()
            },
            sendPlayerAdd = { name, list, reason ->
                adds += Triple(name, list, reason)
                "add-${adds.size}"
            },
            historySupported = { historyOn },
            clock = { now },
        )
    val menu = MenuState()
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        session.playerList = playerList()
        host.setContent { WithMenu(menu) { PlayersContent(state, width) } }
        host.setBounds(Bounds(0, 0, width, height))
        frame()
    }

    /** One render frame: poll the session, recompose, lay out. */
    fun frame() {
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
    }

    /** Every node in the tree, parents before children. */
    fun all(): Sequence<VNode> {
        val out = ArrayList<VNode>()

        fun walk(node: VNode) {
            out += node
            node.children.forEach(::walk)
        }
        walk(host.root)
        return out.asSequence()
    }

    /** The button labelled [label]. */
    fun button(label: String): CanvasNode = all().filterIsInstance<CanvasNode>().first { (it.layoutKey as? Pair<*, *>)?.first == label }

    fun hasButton(label: String): Boolean = all().filterIsInstance<CanvasNode>().any { (it.layoutKey as? Pair<*, *>)?.first == label }

    fun field(key: String): TextFieldNode? = all().filterIsInstance<TextFieldNode>().firstOrNull { it.key == key }

    fun texts(): List<String> = all().filterIsInstance<TextNode>().map { it.text }.toList()

    /** The scrolling list of players, when it is showing. */
    fun rows(): List<VNode> =
        all()
            .filterIsInstance<BoxNode>()
            .firstOrNull { it.style.scrollable }
            ?.children
            .orEmpty()

    fun click(node: VNode): Boolean {
        val handled = host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
        return handled
    }

    /** Right-clicks row [index] and returns what its menu offers. */
    fun openMenu(index: Int): List<String> {
        val b = rows()[index].bounds
        check(host.input.contextClicked(b.centerX, b.centerY)) { "row $index has no menu" }
        return menu.options
    }

    /** Right-clicks row [index] and picks [label] from its menu. */
    fun chooseInMenu(
        index: Int,
        label: String,
    ) {
        menu.pick(openMenu(index).indexOf(label).also { check(it >= 0) { "no $label" } })
        frame()
    }

    fun type(
        key: String,
        text: String,
    ) {
        field(key)!!.onValueChange!!.invoke(text)
        frame()
    }

    fun press(key: Int): Boolean {
        val handled = host.input.keyPressed(key)
        frame()
        return handled
    }

    fun detail(
        online: Boolean = true,
        blocked: Boolean = false,
        operator: Boolean = false,
        whitelisted: Boolean = true,
    ) = PlayerDetail("u1", "Alice", "Alice", online, operator, whitelisted, blocked, gameMode = "survival", health = 18.0, maxHealth = 20.0)

    /** Opens Alice's profile with [detail] loaded. */
    fun openAlice(detail: PlayerDetail = detail()) {
        session.playerDetail = detail
        state.select("u1")
        frame()
    }

    fun dispose() = host.dispose()
}
