package dev.ilgax.venus.client.ui.page.settings

import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.WithMenu
import dev.ilgax.venus.client.ui.compose.dropdown
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.compose.switches
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.CONFIG_KIND_BOOLEAN
import dev.ilgax.venus.protocol.CONFIG_KIND_INTEGER
import dev.ilgax.venus.protocol.CONFIG_KIND_LIST
import dev.ilgax.venus.protocol.CONFIG_KIND_SECTION
import dev.ilgax.venus.protocol.CONFIG_KIND_TEXT
import dev.ilgax.venus.protocol.ConfigChange
import dev.ilgax.venus.protocol.ConfigFile
import dev.ilgax.venus.protocol.ConfigFilesPacket
import dev.ilgax.venus.protocol.ConfigResultPacket
import dev.ilgax.venus.protocol.ConfigValue
import dev.ilgax.venus.protocol.ServerProperty
import dev.ilgax.venus.protocol.ServerSettingsPacket
import dev.ilgax.venus.protocol.ServerSettingsResultPacket
import dev.ilgax.venus.state.ConfigContentView
import dev.ilgax.venus.state.ConfigFilesView
import dev.ilgax.venus.state.ServerSettingsView

/** A session whose values the test sets directly. */
class FakeSettingsSession : ServerSettingsSession {
    override var active = true
    override var supported = true
    override var configFilesSupported = true
    override var status = ServerSettingsView()
    override var result: ServerSettingsResultPacket? = null
}

/** The Plugins / Mods tab's session, set directly. */
class FakeConfigSession : ConfigFormsSession {
    override var files = ConfigFilesView()
    override var content = ConfigContentView()
    override var result: ConfigResultPacket? = null
}

data class ConfigSaveCall(
    val path: String,
    val modifiedAt: Long,
    val changes: List<ConfigChange>,
)

data class Confirmation(
    val title: String,
    val message: String,
    val action: () -> Unit,
    val kind: ModalKind,
)

data class ToastCall(
    val kind: ToastKind,
    val title: String,
    val message: String,
)

fun prop(
    key: String,
    value: String,
    secret: Boolean = false,
    readOnly: Boolean = false,
    hasValue: Boolean = value.isNotEmpty(),
) = ServerProperty(key, value, secret, hasValue, readOnly)

/** A server.properties as the server sends it: the keys of the General tab and a few others. */
fun sampleProperties(): List<ServerProperty> =
    listOf(
        prop("motd", "§6My Server\nsecond line"),
        prop("max-players", "20"),
        prop("gamemode", "survival"),
        prop("difficulty", "easy"),
        prop("pvp", "true"),
        prop("spawn-protection", "16"),
        prop("view-distance", "10"),
        prop("level-name", "world"),
        prop("server-port", "25565"),
        prop("online-mode", "true"),
        prop("rcon.password", "", secret = true),
    )

fun configValue(
    path: String,
    kind: String,
    value: String = "",
    items: List<String> = emptyList(),
    comment: String = "",
    editable: Boolean = true,
) = ConfigValue(path.split('.'), kind, value, items, comment, editable)

fun sampleConfigValues(): List<ConfigValue> =
    listOf(
        configValue("general", CONFIG_KIND_SECTION),
        configValue("general.debug", CONFIG_KIND_BOOLEAN, "false", comment = "Print extra logs"),
        configValue("general.max-homes", CONFIG_KIND_INTEGER, "3"),
        configValue("general.prefix", CONFIG_KIND_TEXT, "[Home]"),
        configValue("general.worlds", CONFIG_KIND_LIST, items = listOf("world", "nether")),
        configValue("general.blob", "other", editable = false),
    )

fun configFile(
    path: String,
    owner: String,
    tooBig: Boolean = false,
) = ConfigFile(path, owner, "yaml", 1_024, tooBig)

/**
 * The real Server Settings page content on a [ComposeHost] with a fixed-width font, driven by fake
 * sessions. Clicks go through the host's input dispatcher like the game's would; confirms run at once
 * unless [confirmHook] holds them back.
 */
class SettingsHarness(
    val width: Int = 560,
    val height: Int = 340,
    active: Boolean = true,
    supported: Boolean = true,
    configs: Boolean = true,
) {
    val session = FakeSettingsSession()
    val configSession = FakeConfigSession()
    var settingsRequests = 0
    val saves = mutableListOf<Pair<Map<String, String>, Long>>()
    var fileRequests = 0
    val reads = mutableListOf<Pair<String, Int>>()
    val configSaves = mutableListOf<ConfigSaveCall>()
    val confirms = mutableListOf<Confirmation>()
    val toasts = mutableListOf<ToastCall>()
    var now = 1_000_000L

    /** What the confirm callback does with the action; null runs it at once. */
    var confirmHook: ((() -> Unit) -> Unit)? = null

    val state: ServerSettingsFormState

    val menu = MenuState()
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 16_000_000L

    init {
        session.active = active
        session.supported = supported
        session.configFilesSupported = configs
        state =
            ServerSettingsFormState(
                session = session,
                configSession = configSession,
                requestSettings = { "settings-${++settingsRequests}" },
                saveSettings = { changes, modified ->
                    saves += changes to modified
                    "save-${saves.size}"
                },
                requestConfigFiles = { "files-${++fileRequests}" },
                readConfig = { path, offset ->
                    reads += path to offset
                    val id = "read-${reads.size}"
                    val current = configSession.content
                    configSession.content =
                        if (offset == 0 || current.path != path) {
                            ConfigContentView(path, id, waiting = true)
                        } else {
                            current.copy(requestId = id, waiting = true)
                        }
                    id
                },
                saveConfig = { path, modified, changes ->
                    configSaves += ConfigSaveCall(path, modified, changes)
                    "config-save-${configSaves.size}"
                },
                confirm = { title, message, action, kind ->
                    confirms += Confirmation(title, message, action, kind)
                    confirmHook?.invoke(action) ?: action()
                },
                toast = { kind, title, message -> toasts += ToastCall(kind, title, message) },
                clock = { now },
            )
        host.setContent { WithMenu(menu) { SettingsContent(state, width, FakeMeasurer) } }
        host.setBounds(Bounds(0, 0, width, height))
        // The first frame only composes; the page is polled once the test starts using it, as the screen does after onEnter.
        host.frame(nanos)
    }

    /** One render frame: poll the session, recompose, lay out; a second shows what the poll started. */
    fun frame() {
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
    }

    /** Opens the page like the screen does. */
    fun enter() {
        state.onEnter()
        frame()
    }

    /** Moves the clock on and runs a frame. */
    fun advance(ms: Long) {
        now += ms
        frame()
    }

    /** Opens the page and answers its request with [properties]. */
    fun ready(
        properties: List<ServerProperty> = sampleProperties(),
        modifiedAt: Long = 7,
    ) {
        enter()
        answer(properties, modifiedAt)
    }

    /** Answers the newest server.properties request. */
    fun answer(
        properties: List<ServerProperty>,
        modifiedAt: Long = 7,
        problem: String? = null,
    ) {
        val id = "settings-$settingsRequests"
        session.status = ServerSettingsView(id, ServerSettingsPacket("server_settings", id, properties, modifiedAt, problem))
        frame()
    }

    /** Answers the newest save. */
    fun answerSave(
        success: Boolean,
        message: String = "ok",
    ) {
        session.result = ServerSettingsResultPacket("server_settings_result", "save-${saves.size}", success, message)
        frame()
    }

    // ---- Plugins / Mods ----

    /** Answers the newest config file request. */
    fun answerFiles(
        files: List<ConfigFile>,
        kind: String = "plugin",
    ) {
        val id = "files-$fileRequests"
        configSession.files = ConfigFilesView(id, ConfigFilesPacket("config_files", id, files, addonKind = kind))
        frame()
    }

    /** Answers the newest read with [values] (the next page of a big file when [offset] is above zero). */
    fun answerContent(
        values: List<ConfigValue>,
        offset: Int = 0,
        total: Int = offset + values.size,
        next: Int? = null,
        modifiedAt: Long = 3,
        problem: String? = null,
    ) {
        val current = configSession.content
        configSession.content =
            if (problem != null) {
                current.copy(waiting = false, problem = problem, next = null, complete = true)
            } else {
                current.copy(
                    waiting = false,
                    modifiedAt = modifiedAt,
                    values = current.values + values,
                    total = total,
                    next = next,
                    complete = next == null,
                )
            }
        frame()
    }

    /** Answers the newest config save. */
    fun answerConfigSave(
        success: Boolean,
        message: String = "saved",
    ) {
        configSession.result = ConfigResultPacket("config_result", "config-save-${configSaves.size}", "", success, message)
        frame()
    }

    // ---- The tree ----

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

    fun below(node: VNode): Sequence<VNode> {
        val out = ArrayList<VNode>()

        fun walk(n: VNode) {
            out += n
            n.children.forEach(::walk)
        }
        walk(node)
        return out.asSequence()
    }

    /** The button labelled [label]. */
    fun button(label: String): CanvasNode = all().filterIsInstance<CanvasNode>().first { it.isButton(label) }

    fun hasButton(label: String): Boolean = all().filterIsInstance<CanvasNode>().any { it.isButton(label) }

    private fun CanvasNode.isButton(label: String): Boolean {
        val key = layoutKey as? Pair<*, *> ?: return false
        return key.first == label && key.second !is Boolean
    }

    /** Whether the button reacts to clicks (disabled buttons do not). */
    fun enabled(label: String): Boolean = button(label).onClick != null

    fun field(key: String): TextFieldNode? = all().filterIsInstance<TextFieldNode>().firstOrNull { it.key == key }

    fun fields(): List<TextFieldNode> = all().filterIsInstance<TextFieldNode>().toList()

    fun texts(): List<String> = all().filterIsInstance<TextNode>().map { it.text }.toList()

    fun hasText(text: String): Boolean = texts().any { it == text }

    /** What the tree draws, as the recording canvas saw it. */
    fun drawn(): List<String> = RecordingCanvas().also { NodeRenderer.draw(host.root, it) }.calls

    /** Whether the page draws [text] anywhere (labels are canvas text). */
    fun drawsText(text: String): Boolean = drawn().any { it.startsWith("text '$text' ") }

    /** The label canvas of the row titled [label], in either form. */
    fun labelNode(label: String): CanvasNode =
        all().filterIsInstance<CanvasNode>().first {
            when (val key = it.layoutKey) {
                is Pair<*, *> -> key.first == label && key.second is Boolean
                is Triple<*, *, *> -> key.first == label
                else -> false
            }
        }

    fun hasRow(label: String): Boolean =
        all().filterIsInstance<CanvasNode>().any {
            when (val key = it.layoutKey) {
                is Pair<*, *> -> key.first == label && key.second is Boolean
                is Triple<*, *, *> -> key.first == label
                else -> false
            }
        }

    /** The row titled [label]. */
    fun row(label: String): VNode = labelNode(label).parent!!

    /** The text box inside the row titled [label]. */
    fun rowField(label: String): TextFieldNode? = below(row(label)).filterIsInstance<TextFieldNode>().firstOrNull()

    /** The segmented control inside the row titled [label]. */
    fun rowSegments(label: String): CanvasNode? = below(row(label)).filterIsInstance<CanvasNode>().firstOrNull { it.layoutKey is List<*> }

    /** The on/off switch inside the row titled [label]. */
    fun rowSwitch(label: String): CanvasNode? = below(row(label)).switches().firstOrNull()

    /** A button inside the row titled [label], by its label. */
    fun rowButton(
        label: String,
        text: String,
    ): CanvasNode = below(row(label)).filterIsInstance<CanvasNode>().first { (it.layoutKey as? Pair<*, *>)?.first == text }

    /** Rows currently composed: how many label canvases the tree holds. */
    fun composedRows(): Int =
        all().filterIsInstance<CanvasNode>().count {
            val key = it.layoutKey
            (key is Pair<*, *> && key.second is Boolean && key.first is String) || key is Triple<*, *, *>
        }

    fun click(node: VNode): Boolean {
        val handled = host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
        return handled
    }

    fun click(label: String): Boolean = click(button(label))

    /** Opens the dropdown saying [label] with a click and picks option [index] of its menu. */
    fun choose(
        label: String,
        index: Int,
    ) {
        click(all().dropdown(label)!!)
        check(menu.isOpen) { "the menu of $label did not open" }
        menu.pick(index)
        frame()
    }

    /** Clicks segment [index] of the control [node]; draws first, which is when it learns where its segments are. */
    fun pick(
        node: CanvasNode,
        index: Int,
    ) {
        RecordingCanvas().also { NodeRenderer.draw(host.root, it) }
        @Suppress("UNCHECKED_CAST")
        val labels = node.layoutKey as List<String>
        val segment = SegmentMath.bounds(node.bounds, labels.map(FakeMeasurer::width))[index]
        host.input.mouseClicked(segment.centerX.toDouble(), segment.centerY.toDouble(), 0)
        frame()
    }

    /** Clicks the tab labelled [label]. */
    fun tab(label: String) {
        val tabs = all().filterIsInstance<CanvasNode>().first { (it.layoutKey as? List<*>)?.contains(label) == true }

        @Suppress("UNCHECKED_CAST")
        pick(tabs, (tabs.layoutKey as List<String>).indexOf(label))
    }

    fun type(
        key: String,
        text: String,
    ) {
        field(key)!!.onValueChange!!.invoke(text)
        frame()
    }

    /** Types [text] into the box of the row titled [label]. */
    fun typeInRow(
        label: String,
        text: String,
    ) {
        rowField(label)!!.onValueChange!!.invoke(text)
        frame()
    }

    fun dispose() = host.dispose()
}

/** A readable dump of the tree, for debugging a failing test. */
fun SettingsHarness.dump(): String =
    all().joinToString("\n") { node ->
        val depth = generateSequence(node) { it.parent }.count() - 1
        "  ".repeat(depth) + node::class.simpleName + " " + node.bounds + (if (node is CanvasNode) " key=" + node.layoutKey else "") +
            (if (node is TextNode) " '" + node.text + "'" else "")
    }
