package com.ricmakepeace.courier.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * When a delivery is due or arrived, for a narrow space: [short] is shown ("Today", "Mon",
 * "Until Thu", "20 Nov"), [spoken] is for TalkBack and the AI digest ("expected on Monday").
 */
data class WhenText(val short: String, val spoken: String)

/** Plain-English dates for the screens and notifications (pure java.time, no Android UI). */
object Dates {
    private val dayFormat get() = DateTimeFormatter.ofPattern("EEE d MMM")
    private val timeFormat get() = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

    private val weekdayShort get() = DateTimeFormatter.ofPattern("EEE")
    private val weekdayLong get() = DateTimeFormatter.ofPattern("EEEE")
    private val dateShort get() = DateTimeFormatter.ofPattern("d MMM")
    private val dateLong get() = DateTimeFormatter.ofPattern("d MMMM")

    /**
     * Whole days from today until the expected date: 0 on any day of a range of days that has begun,
     * negative once the last day has passed; null when unknown or already delivered.
     */
    fun daysUntil(d: Delivery): Long? = daysUntil(d, LocalDate.now())

    /** As [daysUntil], counting from [today]. */
    fun daysUntil(d: Delivery, today: LocalDate): Long? {
        if (d.status == DeliveryStatus.DELIVERED) return null
        val expected = d.expected(today) ?: return if (arrivingTodayUndated(d, today)) 0 else null
        return when {
            expected.day > today -> ChronoUnit.DAYS.between(today, expected.day)
            expected.lastDay >= today || outNow(d) -> 0
            else -> ChronoUnit.DAYS.between(today, expected.lastDay)
        }
    }

    /**
     * The lists' order: missed ones, which need the user to act ([NextSteps.looksMissed]), those due today, then a range of days that includes today, then overdue ones
     * (the most recent first: they could come any day), then the days ahead, and no date at the end.
     */
    fun dueOrder(d: Delivery, today: LocalDate): Long {
        if (NextSteps.looksMissed(d)) return -1
        val days = daysUntil(d, today) ?: return Long.MAX_VALUE
        return when {
            days > 0 -> 1 + OVERDUE_MAX + days
            days < 0 -> 1 + minOf(-days, OVERDUE_MAX)
            outNow(d) || d.expected(today)?.let { it.lastDay > today } != true -> 0
            else -> 1
        }
    }

    private const val OVERDUE_MAX = 1_000_000L

    /** Out for delivery is today, even past Parcel's date; not once it was missed. */
    private fun outNow(d: Delivery): Boolean = d.status == DeliveryStatus.OUT_FOR_DELIVERY && !NextSteps.looksMissed(d)

    /** The last expected day has passed and it isn't on the van: "was due", not "expected". */
    private fun isOverdue(d: Delivery, expected: Expected, today: LocalDate) = expected.lastDay < today && !outNow(d)

    /**
     * Parcel gives no date, but it's coming today all the same: it's out for delivery, or today's
     * update wording gives a time ([NotificationRules.timeToday]). Such parcels sort with today's.
     */
    private fun arrivingTodayUndated(d: Delivery, today: LocalDate): Boolean =
        d.expected(today) == null && (d.status == DeliveryStatus.OUT_FOR_DELIVERY || NotificationRules.timeToday(d, today) != null)

    /**
     * When it's due or arrived, as in the list's [Dates.expectedText] but short enough for a widget
     * row: "Today", "Tomorrow", a weekday within the coming week, else "20 Nov". A date range that
     * has started reads "Until Thu". Delivered: the day of the latest event. Null when unknown.
     */
    fun shortWhen(d: Delivery, today: LocalDate): WhenText? {
        if (d.status == DeliveryStatus.DELIVERED) {
            val day = DateParse.parse(d.latestEvent?.date)?.dateTime?.toLocalDate() ?: return null
            return WhenText(shortDay(day, today, delivered = true), "delivered ${spokenDay(day, today, delivered = true)}")
        }
        val expected = d.expected(today)
        val start = expected?.day
            ?: return if (arrivingTodayUndated(d, today)) WhenText("Today", "expected today") else null
        val end = expected.end?.dateTime?.toLocalDate()?.takeIf { it > start }
        return when {
            isOverdue(d, expected, today) -> WhenText(shortDay(expected.lastDay, today), "was due ${spokenDay(expected.lastDay, today)}")
            expected.lastDay < today -> WhenText("Today", "expected today") // late, but out for delivery
            end == null -> WhenText(shortDay(start, today), "expected ${spokenDay(start, today)}")
            start <= today -> WhenText("Until ${shortDay(end, today, midSentence = true)}", "expected by ${spokenDay(end, today, on = false)}")
            ChronoUnit.DAYS.between(today, end) < 7 -> WhenText(
                "${shortDay(start, today)}–${shortDay(end, today)}",
                "expected ${spokenDay(start, today, on = false)} to ${spokenDay(end, today, on = false)}",
            )
            else -> WhenText("From ${shortDay(start, today, midSentence = true)}", "expected from ${spokenDay(start, today, on = false)}")
        }
    }

    /** A weekday is clear within the coming week, or for a delivery that arrived, within the last one. */
    private fun weekdayIsClear(days: Long, delivered: Boolean) = days in 2..6 || (delivered && days in -6..-2)

    /**
     * "Today", "Tomorrow", "Yesterday" (lower case [midSentence]), a weekday where that's clear
     * (see [weekdayIsClear]), else "20 Nov".
     */
    private fun shortDay(date: LocalDate, today: LocalDate, midSentence: Boolean = false, delivered: Boolean = false): String {
        val days = ChronoUnit.DAYS.between(today, date)
        val relative = when (days) {
            0L -> "Today"
            1L -> "Tomorrow"
            -1L -> "Yesterday"
            else -> return date.format(if (weekdayIsClear(days, delivered)) weekdayShort else dateShort)
        }
        return if (midSentence) relative.lowercase() else relative
    }

    /** "today", "tomorrow", "yesterday", else "on Monday" / "on 20 November" ([on] = false drops the "on"). */
    private fun spokenDay(date: LocalDate, today: LocalDate, on: Boolean = true, delivered: Boolean = false): String =
        when (val days = ChronoUnit.DAYS.between(today, date)) {
            0L -> "today"
            1L -> "tomorrow"
            -1L -> "yesterday"
            else -> (if (on) "on " else "") + date.format(if (weekdayIsClear(days, delivered)) weekdayLong else dateLong)
        }

    /** A past moment for "updated …": the time if it was [today], "yesterday", else "12 Nov". */
    fun shortMoment(moment: LocalDateTime, today: LocalDate, formatTime: (LocalTime) -> String): String =
        when (ChronoUnit.DAYS.between(moment.toLocalDate(), today)) {
            0L -> formatTime(moment.toLocalTime())
            1L -> "yesterday"
            else -> moment.toLocalDate().format(dateShort)
        }

    /** A coming moment for "next check around …": the time if it's [today], "9:00 tomorrow", else "9:00 on Mon 17 Nov". */
    fun comingMoment(moment: LocalDateTime, today: LocalDate): String {
        val time = moment.format(timeFormat)
        return when (ChronoUnit.DAYS.between(today, moment.toLocalDate())) {
            0L -> time
            1L -> "$time tomorrow"
            else -> "$time on ${moment.format(dayFormat)}"
        }
    }

    /** A day as [expectedText] words it: "today", "tomorrow", else "Thu 10 Dec". */
    fun dayName(date: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, date)) {
        0L -> "today"
        1L -> "tomorrow"
        else -> date.format(dayFormat)
    }

    fun expectedText(d: Delivery): String? = expectedText(d, LocalDate.now())

    /**
     * As [expectedText], counting from [today]. A time for today that only the carrier's update
     * wording gives ([NotificationRules.timeToday]) counts too, so the app says what the live card says.
     */
    fun expectedText(d: Delivery, today: LocalDate): String? {
        NotificationRules.timeToday(d, today)?.let { t ->
            val from = t.start.format(timeFormat)
            return "Expected today, " + (t.end?.let { "$from – ${it.format(timeFormat)}" } ?: from)
        }
        val expected = d.expected(today) ?: return d.dateExpected?.let { "Expected $it" }
        val (start, end) = expected
        val startDay = expected.day
        val day = dayName(startDay, today)
        if (isOverdue(d, expected, today)) {
            // Waiting to be collected: it came, so the day it was due says nothing.
            return if (d.status == DeliveryStatus.READY_FOR_PICKUP) null else "Was due ${expected.lastDay.format(dayFormat)}"
        }
        return when {
            expected.lastDay < today -> "Expected today" // late, but out for delivery
            end != null && end.dateTime.toLocalDate() != startDay ->
                "Expected ${start.dateTime.format(dayFormat)} – ${end.dateTime.format(dayFormat)}"
            start.hasTime && end?.hasTime == true ->
                "Expected $day, ${start.dateTime.format(timeFormat)} – ${end.dateTime.format(timeFormat)}"
            start.hasTime -> "Expected $day, ${start.dateTime.format(timeFormat)}"
            else -> "Expected $day"
        }.replaceFirstChar { it.uppercase() }
    }

    /**
     * An event's date for display. A date we can't read is shown as given, unless it has no digits:
     * some carriers send a placeholder such as "--//--" when they have no date, so that's null.
     * The time stays the carrier's own; where the scan's [zone] (from [ScanZones]) keeps a different
     * clock from the [phone]'s, its name follows: "Mon 12 Jan · 09:58 GMT".
     */
    fun eventDate(raw: String, zone: ZoneId? = null, phone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String? =
        eventDate(raw, zone, phone, locale, long = false)

    /**
     * As [eventDate] but for TalkBack, with the zone's full name ("09:58 Greenwich Mean Time"),
     * since "BST" or "CEST" would be spelled out or read as a word.
     */
    fun eventDateSpoken(raw: String, zone: ZoneId?, phone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String? =
        eventDate(raw, zone, phone, locale, long = true)

    private fun eventDate(raw: String, zone: ZoneId?, phone: ZoneId, locale: Locale, long: Boolean): String? {
        val p = DateParse.parse(raw) ?: return raw.trim().takeIf { s -> s.any(Char::isDigit) }
        val day = p.dateTime.format(dayFormat)
        if (!p.hasTime) return day
        val label = ScanZones.label(p.dateTime, zone, phone, locale, long)
        return "$day · ${p.dateTime.format(timeFormat)}" + if (label != null) " $label" else ""
    }

    private val numericDate = Regex("""(?<![\dA-Za-z]|\d[./-])(?:(\d{4})([-/.])(\d{1,2})\2(\d{1,2})|(\d{1,2})([-/.])(\d{1,2})\6(\d{4}))(?![\dA-Za-z]|[./-]\d)""")

    /**
     * Carrier text with its all-number dates made readable: "delivered on 22-11-2026" becomes
     * "delivered on Sun 22 Nov". Year-first dates are read as year-month-day. Otherwise day-month,
     * unless only month-day makes sense (11/22/2026). Anything that isn't a real date in 2000-2099
     * is left alone. The result depends only on the text, so the same update always reads the same.
     */
    fun friendlyDatesIn(text: String): String {
        if (text.none(Char::isDigit)) return text
        return numericDate.replace(text) { m ->
            val g = m.groupValues
            val date = if (g[1].isNotEmpty()) {
                date(g[1].toInt(), g[3].toInt(), g[4].toInt())
            } else {
                val a = g[5].toInt()
                val b = g[7].toInt()
                val year = g[8].toInt()
                if (a <= 12 && b > 12) date(year, a, b) else date(year, b, a)
            }
            date?.format(dayFormat) ?: m.value
        }
    }

    private fun date(year: Int, month: Int, day: Int): LocalDate? =
        if (year in 2000..2099) runCatching { LocalDate.of(year, month, day) }.getOrNull() else null

    fun updatedAgo(millis: Long): String {
        if (millis == 0L) return "Not updated yet"
        val minutes = (System.currentTimeMillis() - millis) / 60_000
        return when {
            minutes < 1 -> "Updated just now"
            minutes < 60 -> "Updated $minutes min ago"
            minutes < 24 * 60 -> "Updated ${minutes / 60} h ago"
            else -> "Updated ${minutes / (24 * 60)} d ago"
        }
    }
}
