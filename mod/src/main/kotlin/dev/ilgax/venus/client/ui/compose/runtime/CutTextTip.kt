package dev.ilgax.venus.client.ui.compose.runtime

import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.node.VNode

/** Finds the text under the pointer that is cut off, so the page can show all of it once the pointer has rested there. */
class CutTextTip(
    private val input: InputDispatcher,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var over: VNode? = null
    private var since = 0L

    /** The whole text at [x] and [y], wrapped to [maxWidth], or null while nothing there is cut off or [delayMs] isn't over. */
    fun lines(
        measurer: TextMeasurer,
        x: Int,
        y: Int,
        maxWidth: Int,
        delayMs: Long,
    ): List<String>? {
        val node = input.hitTest(x, y) { true }?.takeIf { it.shown }
        if (node !== over) {
            over = node
            since = clock()
        }
        val text = node?.cutText(measurer) ?: return null
        if (clock() - since < delayMs) return null
        return wrap(text, maxWidth, measurer)
    }

    /** Forgets what the pointer was over, for when it is off the page. */
    fun clear() {
        over = null
    }

    companion object {
        private const val MAX_LINES = 8

        /** [text] in lines no wider than [maxWidth]: broken at spaces, or inside a word (a long path) that is too wide alone. */
        fun wrap(
            text: String,
            maxWidth: Int,
            measurer: TextMeasurer,
        ): List<String> {
            val lines = mutableListOf<String>()
            var line = ""
            for (word in text.split(' ')) {
                var rest = word
                val joined = if (line.isEmpty()) rest else "$line $rest"
                if (measurer.width(joined) <= maxWidth) {
                    line = joined
                    continue
                }
                if (line.isNotEmpty()) lines += line
                while (rest.length > 1 && measurer.width(rest) > maxWidth) {
                    var end = rest.length - 1
                    while (end > 1 && measurer.width(rest.substring(0, end)) > maxWidth) end--
                    lines += rest.substring(0, end)
                    rest = rest.substring(end)
                }
                line = rest
            }
            if (line.isNotEmpty()) lines += line
            return if (lines.size <= MAX_LINES) lines else lines.take(MAX_LINES - 1) + "..."
        }
    }
}
