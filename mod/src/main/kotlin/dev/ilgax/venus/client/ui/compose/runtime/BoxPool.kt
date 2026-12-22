package dev.ilgax.venus.client.ui.compose.runtime

/**
 * Boxes handed out by name to whoever is on screen. A box is made only when none is free, so there are
 * never more than have been needed at once; a name keeps its box for as long as it is wanted, so
 * what the box holds (focus, caret, typed text) stays with it while other things scroll and change.
 */
class BoxPool<T>(
    private val make: () -> T,
) {
    private val bound = LinkedHashMap<String, T>()
    private val free = ArrayDeque<T>()

    /** Every box made so far, in the order they were made. */
    val all: List<T> get() = made

    private val made = mutableListOf<T>()

    /** The boxes no name has. */
    fun free(): Collection<T> = free

    /** The box of [key], or null while it has none. */
    operator fun get(key: String): T? = bound[key]

    /** The names that have a box, with their boxes. */
    fun bound(): Map<String, T> = bound

    /**
     * Gives every name in [wanted] a box. A name that isn't wanted gives its box back through [freed], unless
     * [keep] says to leave it. Returns the names that got a box just now.
     */
    fun update(
        wanted: Collection<String>,
        keep: (String, T) -> Boolean,
        freed: (T) -> Unit,
    ): Set<String> {
        val iterator = bound.entries.iterator()
        while (iterator.hasNext()) {
            val (key, box) = iterator.next()
            if (key in wanted || keep(key, box)) continue
            iterator.remove()
            freed(box)
            free.addLast(box)
        }
        val fresh = LinkedHashSet<String>()
        for (key in wanted) {
            if (key in bound) continue
            bound[key] = free.removeFirstOrNull() ?: make().also(made::add)
            fresh += key
        }
        return fresh
    }
}
