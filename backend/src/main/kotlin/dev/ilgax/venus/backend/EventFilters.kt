package dev.ilgax.venus.backend

/**
 * Whether [value] passes a trigger's [filter]: comma separated ids or names where `*` stands for anything
 * and "minecraft:" may be left out. A blank filter passes everything.
 */
internal fun eventFilterMatches(
    filter: String,
    value: String,
): Boolean {
    if (filter.isBlank()) return true
    val wanted = value.removePrefix("minecraft:")
    return filter.split(',').map { it.trim().removePrefix("minecraft:") }.filter { it.isNotEmpty() }.any { pattern ->
        val regex = pattern.split('*').joinToString(".*") { Regex.escape(it) }
        Regex(regex, RegexOption.IGNORE_CASE).matches(wanted)
    }
}
