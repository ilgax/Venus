package dev.ilgax.venus.client.ui.page.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.ui.TableSort
import dev.ilgax.venus.protocol.AccessKeyEntry

/** What the key list reads from the live session; tests use a fake. */
interface AccessKeysSession {
    val active: Boolean

    /** Whether the server's Venus can list keys. */
    val supported: Boolean

    /** Null until the server has sent the list. */
    val keys: List<AccessKeyEntry>?
    val total: Int
}

enum class AccessKeysScreen { INACTIVE, UNSUPPORTED, LOADING, READY }

/** The Access page's two tabs and the approved-key list behind the second. */
class AccessKeysPageState(
    private val session: AccessKeysSession,
    private val onRequest: () -> Unit,
    private val onRevoke: (AccessKeyEntry) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var tab by mutableIntStateOf(TAB_REQUESTS)
        private set
    var screen by mutableStateOf(AccessKeysScreen.INACTIVE)
        private set
    var keys by mutableStateOf<List<AccessKeyEntry>>(emptyList())
        private set
    var total by mutableIntStateOf(0)
        private set
    var now by mutableLongStateOf(clock())
        private set
    var sort by mutableStateOf(TableSort(AccessKeysModel.COLUMN_USED, false))

    private var askedAt: Long? = null

    val canRevoke: Boolean get() = total > 1

    val shown: List<AccessKeyEntry> get() = AccessKeysModel.sorted(keys, sort.column, sort.ascending)

    fun pickTab(index: Int) {
        tab = index
        askedAt = null
        poll()
    }

    /** Copies the session into state and asks for the list when it is due. Call once per frame. */
    fun poll() {
        val time = clock()
        // Whole seconds, so ages tick without recomposing every frame.
        if (time / 1000 != now / 1000) now = time
        val received = session.keys
        screen =
            when {
                !session.active -> AccessKeysScreen.INACTIVE
                !session.supported -> AccessKeysScreen.UNSUPPORTED
                received == null -> AccessKeysScreen.LOADING
                else -> AccessKeysScreen.READY
            }
        if (screen == AccessKeysScreen.INACTIVE) askedAt = null
        val current = received.orEmpty()
        if (current != keys) keys = current
        total = session.total
        val due = askedAt.let { it == null || time - it >= AccessKeysModel.REFRESH_MS }
        if (tab == TAB_KEYS && session.active && session.supported && due) {
            askedAt = time
            onRequest()
        }
    }

    fun revoke(key: AccessKeyEntry) {
        if (canRevoke) onRevoke(key)
    }

    companion object {
        const val TAB_REQUESTS = 0
        const val TAB_KEYS = 1
    }
}
