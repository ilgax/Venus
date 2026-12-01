package dev.ilgax.venus.client.ui.page

/** Wording for the times on a player's profile: "3 days ago", "in 2 hours", "12h 40m". */
internal object PlayerTimes {
    private const val MINUTE = 60L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR
    private const val MONTH = 30 * DAY
    private const val YEAR = 365 * DAY

    /** How long before [now] the moment [then] was; both epoch milliseconds. */
    fun ago(
        now: Long,
        then: Long,
    ): String {
        val seconds = (now - then) / 1000
        return if (seconds < MINUTE) "Just now" else "${span(seconds)} ago"
    }

    /** How long after [now] the moment [then] is, or "Expired" once it has passed. */
    fun until(
        now: Long,
        then: Long,
    ): String {
        val seconds = (then - now) / 1000
        return if (seconds <= 0) "Expired" else "in ${span(seconds)}"
    }

    /** A length of time such as "12h 40m" or "3d 4h". */
    fun duration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        return when {
            s < MINUTE -> "<1m"
            s < DAY -> "${s / HOUR}h ${s % HOUR / MINUTE}m"
            else -> "${s / DAY}d ${s % DAY / HOUR}h"
        }
    }

    private fun span(seconds: Long): String =
        when {
            seconds < HOUR -> unit(seconds / MINUTE, "minute")
            seconds < DAY -> unit(seconds / HOUR, "hour")
            seconds < MONTH -> unit(seconds / DAY, "day")
            seconds < YEAR -> unit(seconds / MONTH, "month")
            else -> unit(seconds / YEAR, "year")
        }

    private fun unit(
        count: Long,
        name: String,
    ): String = "$count $name${if (count == 1L) "" else "s"}"
}
