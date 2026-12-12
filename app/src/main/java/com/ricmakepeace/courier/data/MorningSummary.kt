package com.ricmakepeace.courier.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The morning's "due today" notification: one glance at what's expected, instead of opening the app.
 *
 * It costs no extra reads of Parcel: the first background check from the morning time until noon
 * posts it from what that check fetched (or the saved list, when it didn't need to fetch), once a
 * day. The planner makes sure a check lands at the morning time ([nextAt]).
 */
object MorningSummary {
    /** When it comes without quiet hours. */
    val DEFAULT_TIME: LocalTime = LocalTime.of(7, 0)

    /** After this, the day is under way and a summary would be news nobody asked for. */
    private val CUTOFF: LocalTime = LocalTime.NOON

    /** The summary's words: [lines], one per parcel, only when there are several; [deliveryId] only when there's one. */
    data class Text(val title: String, val line: String, val lines: List<String>, val deliveryId: String?)

    /**
     * The end of quiet hours when they're on, since the first check after them catches up on the
     * night anyway; otherwise [DEFAULT_TIME].
     */
    fun time(s: NotificationSettings): LocalTime =
        if (afterQuietHours(s)) LocalTime.of(s.quietEnd / 60, s.quietEnd % 60) else DEFAULT_TIME

    /** Quiet hours that actually quieten anything ([NotificationRules.inQuietHours] ignores a zero-length span). */
    private fun afterQuietHours(s: NotificationSettings) = s.quietHours && s.quietStart != s.quietEnd

    /**
     * From the morning time until noon. Quiet hours that end at noon or later (a late sleeper's)
     * still get their summary when they end: until midnight rather than never.
     */
    private fun inWindow(t: LocalTime, morning: LocalTime): Boolean = t >= morning && (t < CUTOFF || morning >= CUTOFF)

    /** Whether a check at [now] should post the summary: it's on, in the morning window, and not done today. */
    fun isDue(now: LocalDateTime, s: NotificationSettings, lastDone: LocalDate?): Boolean =
        s.morningSummary && lastDone != now.toLocalDate() && inWindow(now.toLocalTime(), time(s))

    /**
     * The next morning time after [now], so the planner can bring a later check forward to it
     * (daily checks at 18:00 would otherwise miss every morning). Null when the summary is off.
     */
    fun nextAt(now: LocalDateTime, s: NotificationSettings): LocalDateTime? {
        if (!s.morningSummary) return null
        val today = now.toLocalDate().atTime(time(s))
        return if (today > now) today else today.plusDays(1)
    }

    /**
     * Today's parcels, soonest first: not delivered or muted, and expected today (a single date, or
     * a range of days that includes today) or out for delivery. A date that has passed doesn't count:
     * Parcel's estimate is stale, not a promise for today. Those with a time come before those without.
     */
    fun dueToday(deliveries: List<Delivery>, muted: Set<String>, today: LocalDate): List<Delivery> =
        deliveries
            .filter { it.status != DeliveryStatus.DELIVERED && it.id !in muted && (it.status == DeliveryStatus.OUT_FOR_DELIVERY || expectedOn(it, today)) }
            // Stable, so parcels without a time keep Parcel's own order.
            .sortedWith(compareBy(nullsLast()) { NotificationRules.timeToday(it, today)?.start })

    private fun expectedOn(d: Delivery, today: LocalDate): Boolean {
        val expected = d.expected(today) ?: return false
        val first = expected.day
        val last = expected.end?.dateTime?.toLocalDate()?.takeIf { it >= first } ?: first
        return today in first..last
    }

    /**
     * One parcel: its name, then "Due today · 11:23–12:23". Several: "2 parcels due today", the names
     * in the collapsed line, and a line each when opened out ("Nike trainers · 11:23–12:23").
     * Null when nothing's due. [due] comes from [dueToday].
     */
    fun text(due: List<Delivery>, today: LocalDate, is24Hour: Boolean): Text? {
        fun window(d: Delivery) = NotificationRules.timeToday(d, today)?.label(is24Hour)
        val only = due.singleOrNull()
        if (only != null) {
            val line = listOfNotNull("Due today", window(only)).joinToString(" · ")
            return Text(only.description, line, emptyList(), only.id)
        }
        if (due.isEmpty()) return null
        return Text(
            "${due.size} parcels due today",
            due.joinToString(", ") { it.description },
            due.map { d -> listOfNotNull(d.description, window(d)).joinToString(" · ") },
            null,
        )
    }

    /** Settings' line under the switch, with the time as the rest of the app shows it. */
    fun settingText(s: NotificationSettings, is24Hour: Boolean): String {
        val at = NotificationRules.clock(LocalDate.now().atTime(time(s)), is24Hour)
        return "One notification with the parcels due that day, " + if (afterQuietHours(s)) "when quiet hours end at $at" else "at $at"
    }
}
