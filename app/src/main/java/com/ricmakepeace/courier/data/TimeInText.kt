package com.ricmakepeace.courier.data

import java.time.DateTimeException
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * A delivery window in a carrier's update wording, for when Parcel gives no time of its own:
 * "Your parcel will be with you today between 11:23 and 12:23" (DPD), "due 2-4pm", "from 9:30am".
 * Reads only clear clock times: "11:23", or with am/pm ("2pm", "2.30pm"). A bare "2" could be
 * anything, and "10.12" is as likely a date as a time. A deadline ("by 10pm") isn't a window, so
 * it's left alone, as is any update that names another day or date.
 */
object TimeInText {
    data class Window(val start: LocalTime, val end: LocalTime?)

    // 2pm, 2:30 pm, 2.30pm, 2 p.m. Not "5 Amazon Way".
    private const val TIME = """(\d{1,2})(?:[:.](\d{2}))?\s*([ap])\.?m\.?(?![a-z])"""

    // 11:23, but not part of a longer number ("11:23:45").
    private const val CLOCK = """(\d{1,2}):(\d{2})(?![:.]?\d)"""
    private const val TIME_OR_CLOCK = """(?:$TIME|$CLOCK)"""
    private const val DASH = """\s*(?:-|–|—|(?<![a-z])(?:to|until|till)(?![a-z]))\s*"""

    /** "2-4pm", "11-1pm": the am/pm at the end goes for both. */
    private val sharedSuffix = Regex("""(?<![\d:.])(\d{1,2})(?:[:.](\d{2}))?$DASH$TIME""", RegexOption.IGNORE_CASE)
    private val between = Regex("""\bbetween\s+$TIME_OR_CLOCK\s+and\s+$TIME_OR_CLOCK""", RegexOption.IGNORE_CASE)
    private val range = Regex("""(?<![\d:.])$TIME_OR_CLOCK$DASH$TIME_OR_CLOCK""", RegexOption.IGNORE_CASE)
    private val from = Regex("""\b(?:from|after)\s+$TIME_OR_CLOCK""", RegexOption.IGNORE_CASE)

    /** Days by name: "tomorrow", "Friday", "Fri", "Thurs", "Weds". */
    private val dayName = Regex(
        """\b(tomorrow|yesterday|next week|monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tues?|weds?|thu(?:rs?)?|fri|sat|sun)\b""",
        RegexOption.IGNORE_CASE,
    )
    // Whole month names or their short forms only, so "5 Market Street" isn't March.
    private const val MONTH_WORD =
        "(?:january|february|march|april|may|june|july|august|september|october|november|december|" +
            "jan|feb|mar|apr|jun|jul|aug|sept?|oct|nov|dec)"

    // 12/12, 3.12.2026, 03-12-26: day first, as in the UK. Not "2.30pm".
    private val numericDate = Regex("""(?<![\d:./-])(\d{1,2})[./-](\d{1,2})(?:[./-](\d{2}|\d{4}))?(?![\d:])(?!\s*[ap]\.?m)""", RegexOption.IGNORE_CASE)
    private val isoDate = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")

    // "12 Dec", "12th December", "Dec 12".
    private val dayMonth = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+($MONTH_WORD)\b""", RegexOption.IGNORE_CASE)
    private val monthDay = Regex("""\b($MONTH_WORD)\s+(\d{1,2})(?:st|nd|rd|th)?\b""", RegexOption.IGNORE_CASE)

    /**
     * The window in [text], or null if there's no clear one, or the text names a day other than
     * [today] ("tomorrow", "Friday", "12 Dec"). "Thursday between 11:23 and 12:23" counts on a Thursday.
     */
    fun find(text: String, today: LocalDate): Window? = if (namesAnotherDay(text, today)) null else windowIn(text)

    /** The window in [text], whatever day it's about: [find] without the day check. */
    internal fun windowIn(text: String): Window? {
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

    /** True when [text] is about a day other than [today]: by name, or as a date. */
    fun namesAnotherDay(text: String, today: LocalDate): Boolean {
        val todayShort = today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.UK).lowercase().take(3)
        if (dayName.findAll(text).any { it.value.lowercase().take(3) != todayShort }) return true
        fun other(day: Int, month: Int, year: Int?): Boolean {
            val y = when {
                year == null -> today.year
                year < 100 -> 2000 + year
                else -> year
            }
            return try {
                LocalDate.of(y, month, day) != today
            } catch (_: DateTimeException) {
                false // not a date after all ("2.30", "11.45")
            }
        }
        return numericDate.findAll(text).any {
            val a = it.groupValues[1].toInt()
            val b = it.groupValues[2].toInt()
            // Day first, unless only month first makes sense (11/22/2026), as in Dates.friendlyDatesIn.
            if (a <= 12 && b > 12) other(b, a, it.groupValues[3].toIntOrNull()) else other(a, b, it.groupValues[3].toIntOrNull())
        } ||
            isoDate.findAll(text).any { other(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt()) } ||
            dayMonth.findAll(text).any { other(it.groupValues[1].toInt(), month(it.groupValues[2]), null) } ||
            monthDay.findAll(text).any { other(it.groupValues[2].toInt(), month(it.groupValues[1]), null) }
    }

    /**
     * Dates written as "12 Dec" or, failing those, "Dec 12", in order, each in the year that puts it
     * closest to [near]. (All-number dates with a year are already words: [Dates.friendlyDatesIn].)
     */
    internal fun datesIn(text: String, near: LocalDate): List<LocalDate> {
        val found = dayMonth.findAll(text).mapNotNull { Redelivery.nearest(it.groupValues[1].toInt(), month(it.groupValues[2]), near) }.toList()
        // Not both at once: "12 Dec 10:00" also looks like "Dec 10".
        return found.ifEmpty {
            monthDay.findAll(text).mapNotNull { Redelivery.nearest(it.groupValues[2].toInt(), month(it.groupValues[1]), near) }.toList()
        }
    }

    private fun month(word: String): Int = Month.entries.first { it.name.startsWith(word.take(3).uppercase()) }.value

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
