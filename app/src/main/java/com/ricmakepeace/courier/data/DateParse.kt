package com.ricmakepeace.courier.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Parcel passes carrier dates through as strings, so accept the common shapes. */
object DateParse {
    data class Parsed(val dateTime: LocalDateTime, val hasTime: Boolean)

    private val withTime = listOf(
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy-MM-dd'T'HH:mm",
        "dd.MM.yyyy HH:mm:ss",
        "dd.MM.yyyy HH:mm",
    ).map { DateTimeFormatter.ofPattern(it, Locale.US) }

    private val dateOnly = listOf("yyyy-MM-dd", "dd.MM.yyyy")
        .map { DateTimeFormatter.ofPattern(it, Locale.US) }

    fun parse(raw: String?): Parsed? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        runCatching {
            val dt = OffsetDateTime.parse(s).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
            return Parsed(dt, true)
        }
        for (f in withTime) {
            runCatching {
                val dt = LocalDateTime.parse(s, f)
                return Parsed(dt, dt.toLocalTime() != LocalTime.MIDNIGHT)
            }
        }
        for (f in dateOnly) {
            runCatching { return Parsed(LocalDate.parse(s, f).atStartOfDay(), false) }
        }
        return null
    }

    /**
     * A timestamp at midnight (UTC or local) is how a date-only estimate comes through,
     * so treat it as a date with no time rather than "due at 00:00".
     */
    fun fromEpoch(value: Long): Parsed {
        val seconds = if (value > 100_000_000_000L) value / 1000 else value
        val instant = Instant.ofEpochSecond(seconds)
        val utc = instant.atZone(ZoneOffset.UTC).toLocalDateTime()
        if (utc.toLocalTime() == LocalTime.MIDNIGHT) return Parsed(utc, false)
        val local = instant.atZone(ZoneId.systemDefault()).toLocalDateTime()
        return Parsed(local, local.toLocalTime() != LocalTime.MIDNIGHT)
    }
}
