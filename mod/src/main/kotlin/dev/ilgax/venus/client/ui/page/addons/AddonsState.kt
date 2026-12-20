package dev.ilgax.venus.client.ui.page.addons

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.ActionResult
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.ADDON_SOURCE_MODRINTH
import dev.ilgax.venus.protocol.AddonActionResultPacket
import dev.ilgax.venus.protocol.AddonInfoPacket
import dev.ilgax.venus.protocol.AddonInstalledEntryPacket
import dev.ilgax.venus.protocol.AddonProjectPacket
import dev.ilgax.venus.protocol.AddonVersionPacket
import dev.ilgax.venus.state.AddonInstalledView
import dev.ilgax.venus.state.AddonSearchView
import dev.ilgax.venus.state.AddonVersionsView

/**
 * What the Addons page reads from the live session. In the game this is `SessionState` and
 * `AddonState`; tests use a fake. Reads must be cheap: [AddonsState.poll] makes them every frame.
 */
interface AddonsSession {
    /** Whether the Venus session is authenticated and live. */
    val active: Boolean

    /** What the server says about itself (loader, Minecraft version, sources), or null until it answers. */
    val info: AddonInfoPacket?
    val infoError: String?
    val search: AddonSearchView

    /** The open project's versions, or null while the list is showing. */
    val versions: AddonVersionsView?
    val installed: AddonInstalledView

    /** The newest answer to an install, update or remove. */
    val actionResult: AddonActionResultPacket?

    /** Changes waiting for a server restart. */
    val pendingChanges: Int

    /** Leaves the open project. */
    fun closeVersions()

    /** Marks a project installed in the current results. */
    fun markInstalled(projectId: String)
}

/** What the Addons page shows right now. */
enum class AddonsView {
    /** No live session: asks to authenticate. */
    INACTIVE,

    /** Waiting for the server's info. */
    LOADING,

    /** The server could not answer the info request. */
    ERROR,

    /** The server never answered: its Venus is too old for this page. */
    UNSUPPORTED,

    /** Browse or Installed. */
    LIST,

    /** A project's detail card. */
    DETAIL,
}

/** A plain copy of the page's state, for tests. */
data class AddonsUiSnapshot(
    val view: AddonsView,
    val tab: AddonsTab,
    val query: String,
    val sort: String,
    val allVersions: Boolean,
    val source: String,
    val pendingKey: String?,
    val pendingRequestId: String?,
    val lightbox: Int?,
    val galleryOffset: Int,
    val requestedInfo: Boolean,
)

/**
 * Everything the Compose Addons page knows and does, apart from drawing it: Browse and Installed,
 * the search, sort and source, the open project with its gallery and versions, and the install,
 * update and remove actions with their confirmation and toast. The fields are Compose state, so
 * the composables read them and recompose when they change; the methods are what clicks and keys
 * call.
 *
 * The session is not Compose state, so [poll] copies what the page shows from it each frame (a
 * handful of reference checks). It also does what the classic page did while drawing: asks for the
 * info, runs the first search, searches once typing settles, asks for the next page when the list
 * reaches its end and settles the answer to an action. Requests and callbacks are injected like
 * the classic page's; the state has no Minecraft in it.
 */
class AddonsState(
    private val session: AddonsSession,
    private val requestInfo: () -> String,
    /** query, sort, allVersions, source, append */
    private val searchRequest: (String, String, Boolean, String, Boolean) -> String,
    private val requestVersions: (AddonProjectPacket, Boolean) -> String,
    private val requestInstalled: (Boolean) -> String,
    /** action, projectId, versionId, file, source */
    private val actionRequest: (String, String?, String?, String?, String) -> String,
    /** Asks before a destructive action (title, message, action, kind). */
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    /** kind, title, message */
    private val toast: (ToastKind, String, String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    /** An error toast that offers to run the failed request again (title, message, retry). */
    private val failed: (String, String, () -> Unit) -> Unit = { title, message, _ -> toast(ToastKind.DANGER, title, message) },
) {
    // ---- What the session says (refreshed by poll) ----
    var sessionActive by mutableStateOf(false)
        private set
    var info by mutableStateOf<AddonInfoPacket?>(null, referentialEqualityPolicy())
        private set
    var infoError by mutableStateOf<String?>(null)
        private set
    var search by mutableStateOf(AddonSearchView(), referentialEqualityPolicy())
        private set
    var versions by mutableStateOf<AddonVersionsView?>(null, referentialEqualityPolicy())
        private set
    var installed by mutableStateOf(AddonInstalledView(), referentialEqualityPolicy())
        private set
    var pendingChanges by mutableIntStateOf(0)
        private set

    /** Whether the server has stayed silent too long to be asked again: its Venus lacks this page. */
    var infoTimedOut by mutableStateOf(false)
        private set

    // ---- The page itself ----
    var tab by mutableStateOf(AddonsTab.BROWSE)
        private set
    var query by mutableStateOf("")
        private set
    var sort by mutableStateOf(AddonsModel.SORTS.first())
        private set
    var allVersions by mutableStateOf(false)
        private set

    /** Where Browse searches: Modrinth, or Hangar on Paper. */
    var source by mutableStateOf(ADDON_SOURCE_MODRINTH)
        private set
    var pendingKey by mutableStateOf<String?>(null)
        private set
    var pendingRequestId by mutableStateOf<String?>(null)
        private set

    /** How the last request ended, so its button can flash a ✓ or ✗. */
    var lastResult by mutableStateOf<ActionResult?>(null)
        private set

    /** The first gallery thumbnail the strip shows. */
    var galleryOffset by mutableIntStateOf(0)
        private set

    /** The gallery image shown large over the project, if any. */
    var lightbox by mutableStateOf<Int?>(null)
        private set

    /** Scroll position of Browse. */
    val list = LazyListState()

    /** Scroll position of Installed. */
    val installedList = LazyListState()

    /** Scroll position of the open project's versions. */
    val versionList = LazyListState()

    var requestedInfo = false
        private set
    private var requestedInstalled = false
    private var infoRequestedAt = 0L
    private var queryChangedAt = 0L
    private var pendingProjectId: String? = null

    /** Sends the last install, update or removal again, for the error toast's Retry. */
    private var lastAction: (() -> Unit)? = null

    /** Which column the installed list is sorted by. */
    var installedSort by mutableStateOf(AddonsModel.INSTALLED_DEFAULT_SORT)

    private val shownInstalled =
        derivedStateOf { AddonsModel.sortInstalled(AddonsModel.filterInstalled(installed.entries, query), installedSort) }

    /** The installed jars that match what was typed. */
    val installedEntries: List<AddonInstalledEntryPacket> get() = shownInstalled.value

    /** What the page shows right now. */
    val view: AddonsView
        get() =
            when {
                !sessionActive && info == null -> AddonsView.INACTIVE
                info == null ->
                    when {
                        infoError != null -> AddonsView.ERROR
                        infoTimedOut -> AddonsView.UNSUPPORTED
                        else -> AddonsView.LOADING
                    }
                versions != null -> AddonsView.DETAIL
                else -> AddonsView.LIST
            }

    /** Whether the server lets the panel install, update and remove. */
    val canChange: Boolean get() = info?.canInstall == true

    /** Whether the Browse list has another page to ask for, which shows as a last "Loading more..." row. */
    val hasMore: Boolean get() = search.nextOffset != null

    // ---- Per frame ----

    /** Copies the session into state and does what the page owes the server. Call once per frame while the page shows. */
    fun poll() {
        val now = clock()
        val active = session.active
        if (active != sessionActive) sessionActive = active
        if (!active) {
            requestedInfo = false
            requestedInstalled = false
        } else if (!requestedInfo) {
            requestInfo()
            requestedInfo = true
            infoRequestedAt = now
        }
        val timedOut = active && session.info == null && now - infoRequestedAt > AddonsModel.INFO_TIMEOUT_MS
        if (timedOut != infoTimedOut) infoTimedOut = timedOut
        val sessionInfo = session.info
        if (sessionInfo !== info) info = sessionInfo
        if (session.infoError != infoError) infoError = session.infoError
        if (session.pendingChanges != pendingChanges) pendingChanges = session.pendingChanges
        if (!active || sessionInfo == null) return

        resolveActionResult()
        if (source !in sessionInfo.sources) source = ADDON_SOURCE_MODRINTH
        if (session.search.requestId == null) runSearch(append = false)
        if (session.search !== search) search = session.search
        if (session.versions !== versions) versions = session.versions
        if (session.installed !== installed) installed = session.installed
        val gallerySize = versions?.gallery?.size ?: 0
        if (lightbox?.let { it >= gallerySize } == true) lightbox = null
        if (versions != null) return

        if (tab == AddonsTab.BROWSE) {
            if (AddonsModel.shouldSearchAfterTyping(query, search.query, queryChangedAt, now)) runSearch(append = false)
            loadMoreIfAtEnd()
        } else if (!requestedInstalled) {
            requestInstalled(false)
            requestedInstalled = true
        }
    }

    /** Reaching the end of the results asks for the next page. */
    private fun loadMoreIfAtEnd() {
        if (!hasMore || search.loading || search.error != null) return
        // The last row is "Loading more..."; once any of it shows, the next page is due.
        if (list.itemsBelow <= 1 && list.viewportHeight > 0) runSearch(append = true)
    }

    // ---- Page lifecycle ----

    /** The page became active: ask the server for its info if that has not happened yet. */
    fun onEnter() {
        if (session.active && !requestedInfo) {
            requestInfo()
            requestedInfo = true
            infoRequestedAt = clock()
        }
    }

    // ---- Header ----

    fun switchTab(next: AddonsTab) {
        if (tab == next) return
        tab = next
        (if (next == AddonsTab.BROWSE) list else installedList).scrollTo(0)
        if (next == AddonsTab.INSTALLED) {
            requestInstalled(false)
            requestedInstalled = true
        }
    }

    fun switchSource(next: String) {
        if (source == next) return
        source = next
        runSearch(append = false)
    }

    /** Sorts by [next] and searches again. */
    fun pickSort(next: String) {
        if (sort == next) return
        sort = next
        runSearch(append = false)
    }

    /** Looks at every Minecraft version ([all]) or only the server's, and searches again. */
    fun pickAllVersions(all: Boolean) {
        if (allVersions == all) return
        allVersions = all
        runSearch(append = false)
    }

    /** Asks the server to read the jars again. */
    fun refreshInstalled() {
        requestInstalled(true)
    }

    fun updateQuery(value: String) {
        query = value
        queryChangedAt = clock()
    }

    private fun runSearch(append: Boolean) {
        if (!append) list.scrollTo(0)
        searchRequest(query.trim(), sort, allVersions, source, append)
    }

    // ---- Project detail ----

    /** Opens [project]'s detail card and asks for its versions. */
    fun openProject(project: AddonProjectPacket) {
        galleryOffset = 0
        lightbox = null
        versionList.scrollTo(0)
        requestVersions(project, allVersions)
    }

    /** Whether the panel's top bar shows the way back here, so the page needs no Back button of its own. */
    var pathShown by mutableStateOf(false)

    /** Leaves the open project for the list. */
    fun closeProject() {
        lightbox = null
        session.closeVersions()
        versions = null
    }

    /** Lists the open project's versions for every Minecraft version, or only the server's. */
    fun pickProjectVersions(all: Boolean) {
        val view = versions ?: return
        if (view.allVersions != all) requestVersions(view.project, all)
    }

    /** Moves the gallery strip by [step] thumbnails, keeping it within the [count] images when [visible] show. */
    fun scrollGallery(
        step: Int,
        count: Int,
        visible: Int,
    ) {
        galleryOffset = AddonsModel.clampGalleryOffset(galleryOffset + step, count, visible)
    }

    fun openLightbox(index: Int) {
        lightbox = index
    }

    fun closeLightbox() {
        lightbox = null
    }

    /** Shows the image after ([step] 1) or before (-1) the large one, wrapping round. */
    fun stepLightbox(step: Int) {
        val count = versions?.gallery?.size ?: return
        val current = lightbox ?: return
        if (count > 0) lightbox = AddonsModel.stepGallery(current, step, count)
    }

    // ---- Actions ----

    /** Installs [project]'s newest matching version. */
    fun install(project: AddonProjectPacket) =
        sendAction("install:${project.projectId}", "install", project.projectId, null, null, project.source)

    /** Installs one [version] of [project]. */
    fun installVersion(
        project: AddonProjectPacket,
        version: AddonVersionPacket,
    ) = sendAction("install:${version.id}", "install", project.projectId, version.id, null, project.source)

    fun update(entry: AddonInstalledEntryPacket) = sendAction("update:${entry.file}", "update", entry.projectId, null, entry.file)

    /** Asks first, then deletes the jar. */
    fun remove(entry: AddonInstalledEntryPacket) {
        confirm(
            "Remove ${entry.name}?",
            "${entry.file} is deleted now. It keeps running until the server restarts.",
            { sendAction("remove:${entry.file}", "remove", entry.projectId, null, entry.file) },
            ModalKind.DANGER,
        )
    }

    private fun sendAction(
        key: String,
        action: String,
        projectId: String?,
        versionId: String?,
        file: String?,
        source: String = ADDON_SOURCE_MODRINTH,
    ) {
        if (pendingRequestId != null) return
        lastAction = { sendAction(key, action, projectId, versionId, file, source) }
        pendingKey = key
        pendingProjectId = projectId
        // A blank id means nothing was sent, so there is nothing to wait for.
        val id = actionRequest(action, projectId, versionId, file, source).ifBlank { null }
        pendingRequestId = id
        if (id == null) pendingKey = null
    }

    private fun resolveActionResult() {
        val requestId = pendingRequestId ?: return
        val result = session.actionResult?.takeIf { it.requestId == requestId } ?: return
        pendingRequestId = null
        pendingKey?.let { lastResult = ActionResult(it, result.success) }
        pendingKey = null
        if (result.success) {
            if (result.action == "install") pendingProjectId?.let(session::markInstalled)
            toast(ToastKind.SUCCESS, "Restart to apply", result.message)
            requestInstalled(false)
        } else {
            val again = lastAction
            if (again !=
                null
            ) {
                failed("Couldn't ${result.action}", result.message, again)
            } else {
                toast(ToastKind.DANGER, "Couldn't ${result.action}", result.message)
            }
        }
        pendingProjectId = null
    }

    /** A plain copy of the page's state. */
    fun snapshot(): AddonsUiSnapshot =
        AddonsUiSnapshot(
            view = view,
            tab = tab,
            query = query,
            sort = sort,
            allVersions = allVersions,
            source = source,
            pendingKey = pendingKey,
            pendingRequestId = pendingRequestId,
            lightbox = lightbox,
            galleryOffset = galleryOffset,
            requestedInfo = requestedInfo,
        )
}
