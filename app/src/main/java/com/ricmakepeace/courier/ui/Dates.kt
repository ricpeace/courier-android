package com.ricmakepeace.courier.ui

import com.ricmakepeace.courier.data.DateParse
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

object Dates {
    private val dayFormat get() = DateTimeFormatter.ofPattern("EEE d MMM")
    private val timeFormat get() = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

    /** Whole days from today until the expected date; null when unknown or already delivered. */
    fun daysUntil(d: Delivery): Long? {
        if (d.status == DeliveryStatus.DELIVERED) return null
        val start = d.expectedStart ?: return null
        return ChronoUnit.DAYS.between(LocalDate.now(), start.dateTime.toLocalDate())
    }

    private fun dayName(date: LocalDate): String = when (ChronoUnit.DAYS.between(LocalDate.now(), date)) {
        0L -> "today"
        1L -> "tomorrow"
        else -> date.format(dayFormat)
    }

    fun expectedText(d: Delivery): String? {
        val start = d.expectedStart ?: return d.dateExpected?.let { "Expected $it" }
        val end = d.expectedEnd
        val startDay = start.dateTime.toLocalDate()
        val day = dayName(startDay)
        return when {
            end != null && end.dateTime.toLocalDate() != startDay ->
                "Expected ${start.dateTime.format(dayFormat)} – ${end.dateTime.format(dayFormat)}"
            start.hasTime && end?.hasTime == true ->
                "Expected $day, ${start.dateTime.format(timeFormat)} – ${end.dateTime.format(timeFormat)}"
            start.hasTime -> "Expected $day, ${start.dateTime.format(timeFormat)}"
            else -> "Expected $day"
        }.replaceFirstChar { it.uppercase() }
    }

    fun eventDate(raw: String): String {
        val p = DateParse.parse(raw) ?: return raw
        val day = p.dateTime.format(dayFormat)
        return if (p.hasTime) "$day · ${p.dateTime.format(timeFormat)}" else day
    }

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
