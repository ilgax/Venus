package dev.ilgax.venus.client.ui.compose.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Justify
import dev.ilgax.venus.client.ui.compose.runtime.Keys
import dev.ilgax.venus.client.ui.core.Space

/** How tall a list's column header strip is. */
const val TABLE_HEADER_HEIGHT = 16

/** One sortable column of a list: its [key], its header [label], and which way a first click sorts it. */
data class SortColumn(
    val key: String,
    val label: String,
    val startAscending: Boolean = true,
    /** The least width the column takes, its header at the right end; for a right-hand column wider than its label. */
    val width: Int = 0,
)

/** Which column a list is sorted by, and which way. */
data class TableSort(
    val column: String,
    val ascending: Boolean,
) {
    /** A click on [column]'s header: the same column flips, another one starts its own way. */
    fun toggled(column: SortColumn): TableSort =
        if (column.key == this.column) copy(ascending = !ascending) else TableSort(column.key, column.startAscending)

    /** [column]'s header text, with an arrow on the column in force. */
    fun label(column: SortColumn): String =
        when {
            column.key != this.column -> column.label
            ascending -> "${column.label} ▲"
            else -> "${column.label} ▼"
        }
}

/**
 * The header strip above a list: one quiet button per column that sorts by it. It sits outside the
 * list's scroll, so it stays in view. [trailing] columns line up on the right, over the row's
 * right-aligned values, [trailingInset] in from the header's end when the rows have something after them.
 */
@Composable
fun SortHeader(
    leading: List<SortColumn>,
    sort: TableSort,
    onSort: (TableSort) -> Unit,
    mod: Mod = Mod,
    trailing: List<SortColumn> = emptyList(),
    trailingInset: Int = 0,
) {
    Row(mod.fillWidth().height(TABLE_HEADER_HEIGHT), gap = Space.XXS, align = Align.Center) {
        for (column in leading) HeaderButton(column, sort, onSort)
        Spacer(Mod.weight(1f))
        for (column in trailing) {
            if (column.width > 0) {
                Row(Mod.minWidth(column.width), justify = Justify.End) { HeaderButton(column, sort, onSort) }
            } else {
                HeaderButton(column, sort, onSort)
            }
        }
        // The row's own gap makes up the rest of the inset.
        if (trailingInset > 0) Spacer(Mod.width(trailingInset - Space.XXS))
    }
}

@Composable
private fun HeaderButton(
    column: SortColumn,
    sort: TableSort,
    onSort: (TableSort) -> Unit,
) {
    Button(
        sort.label(column),
        { onSort(sort.toggled(column)) },
        Mod.height(TABLE_HEADER_HEIGHT),
        style = ButtonStyle.Ghost,
        horizontalPadding = Space.SM,
    )
}

/**
 * The rows picked with Ctrl- and Shift-click, for actions on several at once. Ctrl (or Cmd)
 * toggles one row; Shift picks the run from the last row clicked; a plain click is not a
 * selection gesture and clears the pick, so the row can do its usual thing.
 */
class RowSelection<K> {
    var selected: Set<K> by mutableStateOf(emptySet())
        private set
    private var anchor: K? = null

    val isEmpty: Boolean get() = selected.isEmpty()

    /** Handles a click on [key] with [modifiers] over rows in [order]; true when it changed the pick. */
    fun click(
        key: K,
        modifiers: Int,
        order: List<K>,
    ): Boolean {
        val toggle = modifiers and (Keys.MOD_CONTROL or Keys.MOD_SUPER) != 0
        val range = modifiers and Keys.MOD_SHIFT != 0
        val from = anchor?.let { order.indexOf(it) } ?: -1
        val to = order.indexOf(key)
        when {
            range && from >= 0 && to >= 0 -> {
                val run = order.subList(minOf(from, to), maxOf(from, to) + 1)
                selected = (if (toggle) selected else emptySet()) + run
            }
            toggle || range -> {
                selected = if (key in selected) selected - key else selected + key
                anchor = key
            }
            else -> {
                clear()
                return false
            }
        }
        return true
    }

    /** Drops rows that are no longer listed. */
    fun retain(keys: Collection<K>) {
        if (selected.any { it !in keys }) selected = selected.filterTo(linkedSetOf()) { it in keys }
    }

    fun clear() {
        if (selected.isNotEmpty()) selected = emptySet()
        anchor = null
    }
}

/** A search box's result count: "12 found" ("50+ found" when more pages wait), or null with no query. */
fun foundLabel(
    query: String,
    count: Int,
    more: Boolean = false,
): String? =
    when {
        query.isBlank() -> null
        count == 0 -> "None"
        more -> "$count+ found"
        else -> "$count found"
    }
