package com.ricmakepeace.courier.data

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

/**
 * A delivery window in a carrier's update wording, for when Parcel gives no time of its own:
 * "Your parcel will be with you today between 11:23 and 12:23" (DPD), "due 2-4pm", "from 9:30am".
 * Reads only clear clock times (with minutes, or am/pm): a bare "2" could be anything. A deadline
 * ("by 10pm") isn't a window, so it's left alone, as is any update that names another day.
 */
object TimeInText {
    data class Window(val start: LocalTime, val end: LocalTime?)

    // 11:23, 11.23, 2pm, 2:30 pm, 2 p.m.
    private const val TIME = """(\d{1,2})(?:[:.](\d{2}))?\s*([ap])\.?m\.?"""
    private const val CLOCK = """(\d{1,2})[:.](\d{2})"""
    private const val TIME_OR_CLOCK = """(?:$TIME|$CLOCK)"""
    private const val DASH = """\s*(?:-|–|—|to|until|till)\s*"""

    /** "2-4pm", "11-1pm": the am/pm at the end goes for both. */
    private val sharedSuffix = Regex("""(?<![\d:.])(\d{1,2})(?:[:.](\d{2}))?$DASH(\d{1,2})(?:[:.](\d{2}))?\s*([ap])\.?m\.?(?![a-z])""", RegexOption.IGNORE_CASE)
    private val between = Regex("""\bbetween\s+$TIME_OR_CLOCK\s+and\s+$TIME_OR_CLOCK""", RegexOption.IGNORE_CASE)
    private val range = Regex("""(?<![\d:.])$TIME_OR_CLOCK$DASH$TIME_OR_CLOCK(?![\d])""", RegexOption.IGNORE_CASE)
    private val from = Regex("""\b(?:from|after)\s+$TIME_OR_CLOCK(?![\d])""", RegexOption.IGNORE_CASE)
    private val otherDay = Regex(
        """\b(tomorrow|monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tue|wed|thu|fri|sat|sun)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The window in [text], or null if there's no clear one, or it names a day other than [today]
     * ("tomorrow", "Friday"). "Thursday between 11:23 and 12:23" counts on a Thursday.
     */
    fun find(text: String, today: DayOfWeek): Window? {
        val todayNames = setOf(today.getDisplayName(TextStyle.FULL, Locale.UK), today.getDisplayName(TextStyle.SHORT, Locale.UK))
            .map { it.lowercase().removeSuffix(".") }
        if (otherDay.findAll(text).any { it.value.lowercase() !in todayNames }) return null
        sharedSuffix.find(text)?.let { m ->
            val g = m.groupValues
            val pm = g[5].equals("p", ignoreCase = true)
            val end = time(g[3], g[4], if (pm) "p" else "a") ?: return@let
            // "11-1pm" starts in the morning; "2-4pm" in the afternoon.
            val start = time(g[1], g[2], if (pm) "p" else "a")?.let { if (it > end) it.minusHours(12) else it } ?: return@let
            window(start, end)?.let { return it }
        }
        for (pattern in listOf(between, range)) {
            pattern.find(text)?.let { m ->
                val g = m.groupValues
                val start = time(g, 1) ?: return@let
                val end = time(g, 6) ?: return@let
                window(start, end)?.let { return it }
            }
        }
        from.find(text)?.let { m -> time(m.groupValues, 1)?.takeIf(::sensible)?.let { return Window(it, null) } }
        return null
    }

    /** A time from the groups of [TIME_OR_CLOCK] starting at [i]: hour, minute, am/pm, then hour, minute. */
    private fun time(g: List<String>, i: Int): LocalTime? =
        if (g[i].isNotEmpty()) time(g[i], g[i + 1], g[i + 2]) else time(g[i + 3], g[i + 4], null)

    private fun time(hour: String, minute: String, amPm: String?): LocalTime? {
        var h = hour.toIntOrNull() ?: return null
        val m = minute.takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        if (m > 59) return null
        when (amPm?.lowercase()) {
            null -> if (h > 23) return null
            "p" -> { if (h !in 1..12) return null; if (h != 12) h += 12 }
            else -> { if (h !in 1..12) return null; if (h == 12) h = 0 }
        }
        return LocalTime.of(h, m)
    }

    private fun window(start: LocalTime, end: LocalTime): Window? =
        Window(start, end).takeIf { sensible(start) && end > start && Duration.between(start, end) <= Duration.ofHours(12) }

    /** Couriers deliver in the day: a "time" outside 05:00-23:00 is more likely something else. */
    private fun sensible(t: LocalTime) = t >= LocalTime.of(5, 0) && t <= LocalTime.of(23, 0)
}
