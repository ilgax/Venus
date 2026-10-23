package dev.ilgax.venus.backend

import java.time.LocalDateTime

/**
 * A five-field cron line: minute, hour, day of month, month, day of week. Each field takes `*`, a
 * number, a range `a-b`, a step (`*`, a range or a start followed by `/n`), and comma lists of those. Day of week is 0-7 with
 * 0 and 7 both Sunday, or mon..sun. As in standard cron, when both day fields are restricted a day
 * matches if either does.
 */
internal class EventCron private constructor(
    private val minutes: Set<Int>,
    private val hours: Set<Int>,
    private val daysOfMonth: Set<Int>,
    private val months: Set<Int>,
    private val daysOfWeek: Set<Int>,
    private val dayOfMonthAny: Boolean,
    private val dayOfWeekAny: Boolean,
) {
    fun matches(time: LocalDateTime): Boolean {
        if (time.minute !in minutes || time.hour !in hours || time.monthValue !in months) return false
        val dayOfMonth = time.dayOfMonth in daysOfMonth
        // java.time numbers Monday 1 to Sunday 7; cron's Sunday is 0.
        val dayOfWeek = time.dayOfWeek.value % 7 in daysOfWeek
        return when {
            dayOfMonthAny && dayOfWeekAny -> true
            dayOfMonthAny -> dayOfWeek
            dayOfWeekAny -> dayOfMonth
            else -> dayOfMonth || dayOfWeek
        }
    }

    companion object {
        private val DAY_NAMES = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")
        private val MONTH_NAMES = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

        /** Parses [line], throwing [IllegalArgumentException] with a message for the panel when it's invalid. */
        fun parse(line: String): EventCron {
            val fields = line.trim().split(Regex("\\s+"))
            require(fields.size == 5) { "A cron line has 5 fields (minute hour day month weekday), e.g. 0 4 * * *." }
            val daysOfWeek = field(fields[4], 0, 7, "weekday") { DAY_NAMES.indexOf(it) }.map { it % 7 }.toSet()
            return EventCron(
                minutes = field(fields[0], 0, 59, "minute"),
                hours = field(fields[1], 0, 23, "hour"),
                daysOfMonth = field(fields[2], 1, 31, "day"),
                months = field(fields[3], 1, 12, "month") { name -> MONTH_NAMES.indexOf(name).let { if (it < 0) -1 else it + 1 } },
                daysOfWeek = daysOfWeek,
                dayOfMonthAny = fields[2] == "*",
                dayOfWeekAny = fields[4] == "*",
            )
        }

        private fun field(
            text: String,
            min: Int,
            max: Int,
            name: String,
            named: (String) -> Int = { -1 },
        ): Set<Int> {
            val values = sortedSetOf<Int>()
            text.lowercase().split(',').forEach { part ->
                require(part.isNotEmpty()) { "The cron $name field has an empty entry." }
                val step = part.substringAfter('/', "1").toIntOrNull()
                require(step != null && step >= 1) { "The cron $name step in \"$part\" must be a number from 1." }
                val range = part.substringBefore('/')
                val (from, to) =
                    when {
                        range == "*" -> min to max
                        '-' in range ->
                            value(range.substringBefore('-'), min, max, name, named) to
                                value(range.substringAfter('-'), min, max, name, named)
                        // "5/15" means from 5 to the end in steps of 15.
                        '/' in part -> value(range, min, max, name, named) to max
                        else -> value(range, min, max, name, named).let { it to it }
                    }
                require(from <= to) { "The cron $name range \"$range\" runs backwards." }
                (from..to step step).forEach(values::add)
            }
            return values
        }

        private fun value(
            text: String,
            min: Int,
            max: Int,
            name: String,
            named: (String) -> Int,
        ): Int {
            val number = text.toIntOrNull() ?: named(text).takeIf { it >= 0 }
            require(number != null && number in min..max) { "The cron $name \"$text\" must be $min to $max." }
            return number
        }
    }
}
