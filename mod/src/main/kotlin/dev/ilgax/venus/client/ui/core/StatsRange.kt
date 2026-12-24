package dev.ilgax.venus.client.ui.core

import kotlinx.serialization.Serializable

/** How far back the Dashboard's trend lines reach. */
@Serializable
enum class StatsRange(
    val label: String,
    val seconds: Int,
) {
    TEN_MINUTES("10 min", 600),
    HOUR("1 h", 3600),
    DAY("24 h", 86_400),
    WEEK("7 d", 604_800),
}
