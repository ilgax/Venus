package dev.ilgax.venus.client.ui.page.activity

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.LazyListState
import dev.ilgax.venus.protocol.ActivityEntry
import dev.ilgax.venus.state.ActivityView

/**
 * What the Activity page reads from the live session. In the game this is `SessionState` and
 * `ActivityState`; tests use a fake. Reads must be cheap: [ActivityPageState.poll] makes them every frame.
 */
interface ActivitySession {
    /** Whether the Venus session is authenticated and live. */
    val active: Boolean

    /** Whether the server's Venus has the Activity page. */
    val supported: Boolean

    /** The entries fetched so far, newest first. */
    val view: ActivityView
}

/** What the Activity page shows right now. */
enum class ActivityScreen {
    /** No live session: asks to authenticate. */
    INACTIVE,

    /** The server's Venus has no Activity. */
    UNSUPPORTED,

    /** The search, the filter and the log. */
    READY,
}

/** A plain copy of the page's state, for tests. */
data class ActivityUiSnapshot(
    val screen: ActivityScreen,
    val query: String,
    val filter: Int,
    val entries: Int,
)

/**
 * Everything the Compose Activity page knows and does, apart from drawing it: the search with its
 * debounce, the category filter, Refresh, and asking for older entries when the list is scrolled to
 * its end. Search and filter are answered by the server, so each change is a fresh request. The fields
 * are Compose state, so the composables read them and recompose when they change; the session is not,
 * so [poll] copies it in each frame, and does what the classic page did while drawing.
 */
class ActivityPageState(
    private val session: ActivitySession,
    /** before id (null for the newest), search text, categories separated by commas (empty for all); returns the request id */
    private val request: (Long?, String, String) -> String,
    private val showPlayerHeads: () -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    // ---- What the session says (refreshed by poll) ----
    var sessionActive by mutableStateOf(false)
        private set
    var supported by mutableStateOf(true)
        private set
    var view by mutableStateOf(ActivityView(), referentialEqualityPolicy())
        private set
    var showHeads by mutableStateOf(true)
        private set

    /** The clock in seconds, so ages on the rows keep counting up. */
    var nowSeconds by mutableLongStateOf(0L)
        private set

    /** Whether the first answer has been waited for so long that the server is not going to give one. */
    var waitedOut by mutableStateOf(false)
        private set

    // ---- The page itself ----

    /** What the search box holds. */
    var queryText by mutableStateOf("")
        private set

    /** Index into [ActivityModel.FILTERS]. */
    var filter by mutableIntStateOf(0)
        private set

    /** Whether the shown list was asked with a search or a category, which changes what "empty" means. */
    var filtered by mutableStateOf(false)
        private set

    /** Scroll position of the log. */
    val list = LazyListState()

    /** The entry under the pointer and where, kept by the rows as they draw so the list can draw its tooltip. */
    var tooltipEntry: ActivityEntry? = null
    var tooltipX = 0
    var tooltipY = 0

    private var query = ""
    private var queryChangedAt = 0L
    private var queryDirty = false
    private var askedQuery = ""
    private var askedFilter = 0
    private var requested = false
    private var requestedAt = 0L
    private var pagingFrom: Long? = null

    /** What the page shows right now. */
    val screen: ActivityScreen
        get() =
            when {
                !sessionActive && view.entries.isEmpty() -> ActivityScreen.INACTIVE
                sessionActive && !supported -> ActivityScreen.UNSUPPORTED
                else -> ActivityScreen.READY
            }

    /** What the list says while it has nothing to show. */
    val emptyText: String get() = ActivityModel.emptyText(view, waitedOut, filtered)

    // ---- Per frame ----

    /** Copies the session into state and does what the page owes the server. Call once per frame while the page shows. */
    fun poll() {
        if (session.active != sessionActive) sessionActive = session.active
        if (session.supported != supported) supported = session.supported
        val heads = showPlayerHeads()
        if (heads != showHeads) showHeads = heads
        if (!sessionActive || !supported) {
            requested = false
            return
        }
        requestIfNeeded()
        if (queryDirty && clock() - queryChangedAt >= ActivityModel.DEBOUNCE_MS) requestFresh()
        val current = session.view
        if (current !== view) view = current
        val timedOut = !current.loaded && clock() - requestedAt > ActivityModel.LOAD_TIMEOUT_MS
        if (timedOut != waitedOut) waitedOut = timedOut
        val seconds = clock() / 1000
        if (seconds != nowSeconds) nowSeconds = seconds
        loadMoreIfAtEnd()
    }

    /** The page became active: ask for the newest entries again. */
    fun onEnter() {
        requested = false
        requestIfNeeded()
    }

    private fun requestIfNeeded() {
        if (!session.active || !session.supported) {
            requested = false
            return
        }
        if (!requested) requestFresh()
    }

    /** Asks for the newest entries with the search and filter as they are now. */
    fun requestFresh() {
        requested = true
        requestedAt = clock()
        queryDirty = false
        askedQuery = query
        askedFilter = filter
        filtered = askedQuery.isNotEmpty() || askedFilter != 0
        pagingFrom = null
        list.scrollTo(0)
        request(null, askedQuery, ActivityModel.categories(askedFilter))
    }

    private fun requestOlder(beforeId: Long) {
        if (pagingFrom == beforeId) return
        pagingFrom = beforeId
        request(beforeId, askedQuery, ActivityModel.categories(askedFilter))
    }

    private fun loadMoreIfAtEnd() {
        val next = view.nextBeforeId ?: return
        // Until the list has been laid out there is no telling where its end is.
        if (view.loading || list.viewportHeight <= 0) return
        if (ActivityModel.nearEnd(list.position, list.viewportHeight, list.contentHeight)) requestOlder(next)
    }

    // ---- Search and filter ----

    /** The search box changed: the list is asked again once typing pauses. */
    fun updateQuery(text: String) {
        queryText = text
        query = text.trim()
        queryChangedAt = clock()
        queryDirty = true
    }

    /** Shows the entries of filter [index]; picking the filter already shown does nothing once it has been asked for. */
    fun pick(index: Int) {
        if (index == filter && requested) return
        filter = index
        requestFresh()
    }

    /** Steps to the next filter, for when they do not fit as segments. */
    fun cycleFilter() = pick((filter + 1) % ActivityModel.FILTERS.size)

    /** A plain copy of the page's state. */
    fun snapshot(): ActivityUiSnapshot = ActivityUiSnapshot(screen, query, filter, view.entries.size)
}
