package dev.ilgax.venus.client.ui.page.addons

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.WithMenu
import dev.ilgax.venus.client.ui.compose.dropdown
import dev.ilgax.venus.client.ui.compose.node.BoxNode
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.ImageFit
import dev.ilgax.venus.client.ui.compose.node.TextFieldNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.compose.ui.MenuMath
import dev.ilgax.venus.client.ui.compose.ui.MenuState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.ADDON_SOURCE_HANGAR
import dev.ilgax.venus.protocol.ADDON_SOURCE_MODRINTH
import dev.ilgax.venus.protocol.AddonActionResultPacket
import dev.ilgax.venus.protocol.AddonGalleryImagePacket
import dev.ilgax.venus.protocol.AddonInfoPacket
import dev.ilgax.venus.protocol.AddonInstalledEntryPacket
import dev.ilgax.venus.protocol.AddonProjectPacket
import dev.ilgax.venus.protocol.AddonVersionPacket
import dev.ilgax.venus.state.AddonInstalledView
import dev.ilgax.venus.state.AddonSearchView
import dev.ilgax.venus.state.AddonVersionsView

/** A session whose values the test sets directly; it answers requests the way `AddonState` does. */
class FakeAddonsSession : AddonsSession {
    override var active = true
    override var info: AddonInfoPacket? = null
    override var infoError: String? = null
    override var search = AddonSearchView()
    override var versions: AddonVersionsView? = null
    override var installed = AddonInstalledView()
    override var actionResult: AddonActionResultPacket? = null
    override var pendingChanges = 0
    var closed = 0
    val marked = mutableListOf<String>()

    override fun closeVersions() {
        closed++
        versions = null
    }

    override fun markInstalled(projectId: String) {
        marked += projectId
        search = search.copy(hits = search.hits.map { if (it.projectId == projectId) it.copy(installed = true) else it })
        versions =
            versions?.takeIf { it.project.projectId == projectId }?.let { it.copy(project = it.project.copy(installed = true)) } ?: versions
    }
}

fun addonInfo(
    kind: String = "plugin",
    sources: List<String> = listOf(ADDON_SOURCE_MODRINTH, ADDON_SOURCE_HANGAR),
    canInstall: Boolean = true,
    pending: Int = 0,
) = AddonInfoPacket(
    type = "addon_info",
    requestId = "info-1",
    kind = kind,
    loaders = listOf(if (kind == "mod") "fabric" else "paper"),
    gameVersion = "1.21.4",
    canInstall = canInstall,
    pendingChanges = pending,
    sources = sources,
)

fun addonProject(
    id: String,
    title: String = "Project $id",
    installed: Boolean = false,
    source: String = ADDON_SOURCE_MODRINTH,
    iconUrl: String? = null,
    downloads: Long = 1_500,
) = AddonProjectPacket(
    projectId = id,
    slug = id,
    title = title,
    author = "author",
    description = "Description of $title",
    downloads = downloads,
    follows = 20,
    categories = listOf("utility", "game-mechanics"),
    installed = installed,
    iconUrl = iconUrl,
    source = source,
)

fun addonVersion(
    id: String,
    number: String = "1.$id",
    channel: String = "release",
    externalHost: String? = null,
) = AddonVersionPacket(
    id = id,
    name = "Version $number",
    number = number,
    channel = channel,
    published = "2025-01-02",
    fileName = "$id.jar",
    sizeBytes = 2048,
    gameVersions = listOf("1.21.4"),
    externalHost = externalHost,
)

fun installedEntry(
    file: String,
    name: String = file.removeSuffix(".jar"),
    update: String? = null,
    protected: Boolean = false,
    pending: String? = null,
    projectId: String? = "p-$name",
    projectTitle: String? = name,
) = AddonInstalledEntryPacket(
    file = file,
    name = name,
    version = "1.0",
    projectId = projectId,
    projectTitle = projectTitle,
    source = if (projectId != null) ADDON_SOURCE_MODRINTH else null,
    updateVersionId = update?.let { "v-$it" },
    updateVersion = update,
    pending = pending,
    protected = protected,
)

fun searchResult(
    hits: List<AddonProjectPacket>,
    requestId: String = "search-1",
    total: Int = hits.size,
    nextOffset: Int? = null,
    query: String = "",
) = AddonSearchView(requestId = requestId, query = query, hits = hits, total = total, nextOffset = nextOffset)

/** One search request the page sent. */
data class SearchCall(
    val query: String,
    val sort: String,
    val allVersions: Boolean,
    val source: String,
    val append: Boolean,
)

/** One install, update or remove request the page sent. */
data class ActionCall(
    val action: String,
    val projectId: String?,
    val versionId: String?,
    val file: String?,
    val source: String,
)

/** Records the remote images and empty-state messages the page asked for, and answers [ready] urls as drawn. */
class ImageRecorder(
    private val ready: Set<String> = emptySet(),
) : RecordingCanvas() {
    val images = mutableListOf<String?>()
    val fits = mutableListOf<ImageFit>()
    val empties = mutableListOf<String>()

    override fun emptyState(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        icon: String,
        message: String,
        subtext: String?,
    ) {
        empties += message
    }

    override fun remoteImage(
        url: String?,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fit: ImageFit,
    ): Boolean {
        images += url
        fits += fit
        return url in ready
    }
}

/**
 * The real Addons page content on a [ComposeHost] with a fixed-width font, driven by a fake
 * session. Clicks go through the host's input dispatcher like the game's would.
 */
class AddonsHarness(
    info: AddonInfoPacket? = addonInfo(),
    val width: Int = 560,
    val height: Int = 340,
    active: Boolean = true,
) {
    val session = FakeAddonsSession()
    val infoRequests = mutableListOf<String>()
    val searches = mutableListOf<SearchCall>()
    val versionRequests = mutableListOf<Pair<String, Boolean>>()
    val installedRequests = mutableListOf<Boolean>()
    val actions = mutableListOf<ActionCall>()
    val confirms = mutableListOf<String>()
    val toasts = mutableListOf<Triple<ToastKind, String, String>>()
    var now = 1_000_000L

    /** What the confirm callback does with the action; null runs it at once. */
    var confirmHook: ((() -> Unit) -> Unit)? = null

    /** The id the next action request answers with; blank means nothing was sent. */
    var actionId: (Int) -> String = { "action-$it" }

    val state =
        AddonsState(
            session = session,
            requestInfo = {
                infoRequests += "info"
                "info-1"
            },
            searchRequest = { query, sort, all, source, append ->
                searches += SearchCall(query, sort, all, source, append)
                val id = "search-${searches.size}"
                session.search =
                    if (append) {
                        session.search.copy(requestId = id, loading = true)
                    } else {
                        AddonSearchView(id, query, sort, all, source, loading = true)
                    }
                id
            },
            requestVersions = { project, all ->
                versionRequests += project.projectId to all
                val id = "versions-${versionRequests.size}"
                val gallery =
                    session.versions
                        ?.takeIf { it.project.projectId == project.projectId }
                        ?.gallery
                        .orEmpty()
                session.versions = AddonVersionsView(id, project, all, loading = true, gallery = gallery)
                id
            },
            requestInstalled = { refresh ->
                installedRequests += refresh
                "installed-${installedRequests.size}"
            },
            actionRequest = { action, projectId, versionId, file, source ->
                actions += ActionCall(action, projectId, versionId, file, source)
                actionId(actions.size)
            },
            confirm = { title, _, action, _: ModalKind ->
                confirms += title
                confirmHook?.invoke(action) ?: action()
            },
            toast = { kind, title, message -> toasts += Triple(kind, title, message) },
            clock = { now },
        )
    val menu = MenuState()
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        session.active = active
        session.info = info
        host.setContent { WithMenu(menu) { AddonsContent(state, width, height, FakeMeasurer.lineHeight) } }
        host.setBounds(Bounds(0, 0, width, height))
        frame()
    }

    /** One render frame: poll the session, recompose, lay out. */
    fun frame() {
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
        // A poll can start requests that change the session; one more frame shows them.
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
    }

    /** Moves the clock on and runs a frame. */
    fun advance(ms: Long) {
        now += ms
        frame()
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

    /** Every button labelled [label] (rows repeat theirs), top to bottom. */
    fun buttons(label: String): List<CanvasNode> =
        all()
            .filterIsInstance<CanvasNode>()
            .filter { (it.layoutKey as? Pair<*, *>)?.first == label }
            .sortedBy { it.bounds.y }
            .toList()

    fun field(key: String): TextFieldNode? = all().filterIsInstance<TextFieldNode>().firstOrNull { it.key == key }

    fun texts(): List<String> = all().filterIsInstance<TextNode>().map { it.text }.toList()

    fun hasText(text: String): Boolean = texts().any { it == text }

    /** The rows of the list showing, top to bottom: the children of the scrolling list node. */
    fun rows(): List<BoxNode> =
        all()
            .filterIsInstance<CanvasNode>()
            .firstOrNull { it.style.scrollable }
            ?.children
            ?.filterIsInstance<BoxNode>()
            .orEmpty()
            .sortedBy { it.bounds.y }

    /** The chip-less text of every row: what each row says, joined. */
    fun rowTexts(): List<String> =
        rows().map { row ->
            val out = ArrayList<String>()

            fun walk(node: VNode) {
                if (node is TextNode) out += node.text
                node.children.forEach(::walk)
            }
            walk(row)
            out.joinToString(" | ")
        }

    fun click(node: VNode): Boolean {
        val handled = host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
        return handled
    }

    /** Clicks the button labelled [label]. */
    fun click(label: String): Boolean = click(button(label))

    fun type(
        key: String,
        text: String,
    ) {
        field(key)!!.onValueChange!!.invoke(text)
        frame()
    }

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

    /** Draws the tree onto a canvas that records what it was asked for. */
    fun draw(canvas: RecordingCanvas) = NodeRenderer.draw(host.root, canvas)

    /** Shows a list of [hits] as the answer to the search the page sent. */
    fun answerSearch(
        hits: List<AddonProjectPacket>,
        nextOffset: Int? = null,
        total: Int = hits.size,
    ) {
        val current = session.search
        session.search = current.copy(hits = hits, total = total, nextOffset = nextOffset, loading = false, error = null)
        frame()
    }

    /** Shows the installed jars. */
    fun answerInstalled(
        entries: List<AddonInstalledEntryPacket>,
        notice: String? = null,
    ) {
        session.installed = AddonInstalledView(requestId = "installed-1", entries = entries, loaded = true, notice = notice)
        frame()
    }

    /** Shows the versions of the project the page asked for. */
    fun answerVersions(
        versions: List<AddonVersionPacket>,
        gallery: List<AddonGalleryImagePacket> = emptyList(),
    ) {
        session.versions = session.versions!!.copy(versions = versions, loading = false, gallery = gallery)
        frame()
    }

    /** Right-clicks row [index] and picks [label] from its menu with a click, as in the game. */
    fun chooseInMenu(
        index: Int,
        label: String,
    ) {
        val b = rows()[index].bounds
        check(host.input.contextClicked(b.centerX, b.centerY)) { "row $index has no menu" }
        val option = menu.options.indexOf(label).also { check(it >= 0) { "no $label" } }
        menu.draw(RecordingCanvas(), Bounds(0, 0, width, height), b.centerX, b.centerY)
        val rowHeight = (menu.bounds.height - MenuMath.PAD * 2) / menu.options.size
        menu.click(menu.bounds.centerX, menu.bounds.y + MenuMath.PAD + option * rowHeight + rowHeight / 2)
        frame()
    }

    fun dispose() = host.dispose()
}
