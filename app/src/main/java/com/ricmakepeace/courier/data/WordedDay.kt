package com.ricmakepeace.courier.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** When a delivery is due: Parcel's estimate, or the day the carrier's wording gives. [end] only when there's a window or range. */
data class Expected(val start: DateParse.Parsed, val end: DateParse.Parsed?) {
    val day: LocalDate get() = start.dateTime.toLocalDate()

    /** The last day of a range of days; otherwise [day]. */
    val lastDay: LocalDate get() = end?.dateTime?.toLocalDate()?.coerceAtLeast(day) ?: day
}

/**
 * When this is due, as everything that shows, sorts or plans by date should read it. Parcel's estimate
 * ([Delivery.expectedStart]), unless the carrier's wording gives a later day ([WordedDay.day]):
 * after a missed delivery Parcel often has no date, or still the one that was missed.
 */
fun Delivery.expected(today: LocalDate): Expected? {
    val parcel = expectedStart?.let { Expected(it, expectedEnd) }
    val worded = WordedDay.day(this, today) ?: return parcel
    if (parcel != null && parcel.day >= worded) return parcel
    return Expected(DateParse.Parsed(worded.atStartOfDay(), hasTime = false), end = null)
}

/**
 * The day of a booked redelivery, or today when the carrier says so, from its words. On 11 Dec 2026 Royal
 * Mail's "As requested, we'll arrange a Redelivery for your item on Sat 12 Dec" came with no date from
 * Parcel, so the parcel sat at the bottom of the list without one. The next morning only "Your Item was
 * received by Docklands DO on Sat 12 Dec and is now due for delivery today" was left, still "In transit".
 */
object WordedDay {

    private val DELIVERY = Regex("\\b(?:re-?)?deliver|\\btry again\\b", RegexOption.IGNORE_CASE)

    /** "As requested" can also be another choice, whose date isn't a delivery's ("held until Sat 19 Dec"). */
    private val NOT_A_DELIVERY = Regex("\\b(?:cancel|collect|hold|held|keep|return|pick(?:ed)? up)", RegexOption.IGNORE_CASE)

    private val DUE_TODAY = Regex(
        "\\b(?:due (?:for |to be )?deliver(?:y|ed)|(?:will|to) be (?:delivered|with you)|out for delivery|" +
            "(?:we['’]ll|we will) deliver (?:it|(?:your|the) \\w+)|arriving|expected) (?:later )?today\\b",
        RegexOption.IGNORE_CASE,
    )
    private val NEGATION = Regex("\\b(?:not|no longer|unable|unlikely|cannot)\\b|n['’]t\\b", RegexOption.IGNORE_CASE)

    // Only before a capital, so "Sat. 12 Dec" stays whole.
    private val SENTENCE_END = Regex("(?<=[.!?])\\s+(?=\\p{Lu})")

    private val RELATIVE_DAY = Regex(
        "\\b(?:today|tomorrow|(?:mon|tues|wednes|thurs|fri|satur|sun)day|mon|tues?|weds?|thu(?:rs?)?|fri|sat|sun)\\b",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The newest booked redelivery's day, or [today] when an update says it's due today. Null when there's
     * neither, the wording gives no clear day, or things have moved on (missed again, delivered, ready to
     * collect, a problem).
     */
    fun day(d: Delivery, today: LocalDate): LocalDate? {
        when (d.status) {
            DeliveryStatus.DELIVERED, DeliveryStatus.READY_FOR_PICKUP, DeliveryStatus.EXCEPTION -> return null
            else -> if (NextSteps.looksMissed(d)) return null
        }
        for ((i, e) in d.events.withIndex()) {
            if (NextSteps.saysRebooked(e.text)) {
                val day = dayIn(e.text, DateParse.parse(e.date)?.dateTime?.toLocalDate(), today)
                // Out for delivery means today, unless the booking is the newer news and still to come.
                return day.takeUnless { d.status == DeliveryStatus.OUT_FOR_DELIVERY && (i > 0 || day == null || day < today) }
            }
            if (NextSteps.saysMissed(e.text)) return null
            if (saysDueToday(e, today)) return today
        }
        return null
    }

    /**
     * Whether [e] says "due for delivery today", and its today is [today]: going by its own date or, without
     * one, a date beside those words. With neither, it could be yesterday's news, so no.
     */
    private fun saysDueToday(e: DeliveryEvent, today: LocalDate): Boolean {
        val sentence = e.text.split(SENTENCE_END).firstOrNull { DUE_TODAY.containsMatchIn(it) && !NEGATION.containsMatchIn(it) } ?: return false
        val written = DateParse.parse(e.date)?.dateTime?.toLocalDate() ?: TimeInText.datesIn(sentence, near = today).maxOrNull()
        return written == today
    }

    /**
     * The redelivery day in [text], [written] on that day. Some updates come without a date of their own:
     * "Sat 12 Dec" is then read as the one nearest [today], but "tomorrow" can't be read at all.
     */
    internal fun dayIn(text: String, written: LocalDate?, today: LocalDate): LocalDate? =
        text.split(SENTENCE_END).firstNotNullOfOrNull { sentence ->
            val booked = NextSteps.rebookedAt(sentence) ?: return@firstNotNullOfOrNull null
            if (!DELIVERY.containsMatchIn(sentence) || NOT_A_DELIVERY.containsMatchIn(sentence)) return@firstNotNullOfOrNull null
            // From the booking on: "We tried on Fri 11 Dec and, as requested, will redeliver on Sat 12 Dec".
            val rest = sentence.substring(booked)
            val dates = TimeInText.datesIn(rest, near = written ?: today)
            // "As requested on Fri 11 Dec, we'll redeliver on Sat 12 Dec": the one still to come.
            dates.filter { if (written != null) it > written else it >= today }.minOrNull()
                ?: dates.maxOrNull()
                ?: written?.let { relativeDay(rest, it) }
        }

    private fun relativeDay(text: String, written: LocalDate): LocalDate? {
        val word = RELATIVE_DAY.find(text)?.value?.lowercase() ?: return null
        return when (word) {
            "today" -> written
            "tomorrow" -> written.plusDays(1)
            // The next one: a redelivery booked on a Saturday for "Saturday" is a week away.
            else -> (1L..7L).map(written::plusDays).first { it.dayOfWeek.name.startsWith(word.take(3).uppercase()) }
        }
    }

    /** The real date of [day] and [month] closest to [near], for wording that leaves the year out. */
    internal fun nearest(day: Int, month: Int, near: LocalDate): LocalDate? =
        (near.year - 1..near.year + 1)
            .mapNotNull { runCatching { LocalDate.of(it, month, day) }.getOrNull() }
            .minByOrNull { Math.abs(ChronoUnit.DAYS.between(near, it)) }
}
