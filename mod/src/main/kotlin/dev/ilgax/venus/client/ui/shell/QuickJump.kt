package dev.ilgax.venus.client.ui.shell

/** Something a page offers in the quick jump (Ctrl+K), such as "Back up now". */
class QuickAction(
    val label: String,
    val run: () -> Unit,
)

/**
 * The quick jump box (Ctrl+K): pages, online players and actions, narrowed by what is typed, with
 * one of them picked for Enter.
 */
class QuickJump(
    private val entries: List<Entry>,
) {
    /** One line: what it is called, what kind of thing it is (Page, Player, Action) and what choosing it does. */
    class Entry(
        val label: String,
        val kind: String,
        val run: () -> Unit,
    )

    var query: String = ""
        private set

    /** The picked line in [matches]. */
    var selected: Int = 0
        private set

    /** The lines that match the query, best first, at most [MAX_SHOWN]. */
    var matches: List<Entry> = entries.take(MAX_SHOWN)
        private set

    fun type(text: String) {
        if (query.length + text.length > MAX_QUERY) return
        query += text
        refilter()
    }

    fun backspace() {
        if (query.isEmpty()) return
        query = query.dropLast(1)
        refilter()
    }

    /** Moves the pick by [delta] lines, round from the last to the first. */
    fun move(delta: Int) {
        if (matches.isNotEmpty()) selected = (selected + delta).mod(matches.size)
    }

    fun pick(index: Int) {
        if (index in matches.indices) selected = index
    }

    /** The picked line, or null when nothing matches. */
    fun chosen(): Entry? = matches.getOrNull(selected)

    private fun refilter() {
        matches =
            if (query.isBlank()) {
                entries.take(MAX_SHOWN)
            } else {
                entries
                    .mapNotNull { entry -> score(entry.label, query)?.let { entry to it } }
                    .sortedByDescending { it.second }
                    .map { it.first }
                    .take(MAX_SHOWN)
            }
        selected = 0
    }

    companion object {
        const val MAX_SHOWN = 8
        private const val MAX_QUERY = 40

        /**
         * How well [label] matches [query], higher is better, or null for no match: a label that starts with
         * it, then one with a word that does, then one that holds it, then one with its letters in order.
         */
        fun score(
            label: String,
            query: String,
        ): Int? {
            val text = label.lowercase()
            val wanted = query.trim().lowercase()
            if (wanted.isEmpty()) return 0
            return when {
                text.startsWith(wanted) -> 3000 - text.length
                " $wanted" in text -> 2000 - text.length
                wanted in text -> 1000 - text.length
                inOrder(text, wanted) -> -text.length
                else -> null
            }
        }

        private fun inOrder(
            text: String,
            wanted: String,
        ): Boolean {
            var at = 0
            for (char in wanted) {
                if (char == ' ') continue
                at = text.indexOf(char, at)
                if (at < 0) return false
                at++
            }
            return true
        }
    }
}
