package com.ricmakepeace.courier.data

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class NotifyLevel(val label: String, val detail: String) {
    ALL("Every tracking update", "Each scan the carrier records"),
    STATUS("Status changes", "Shipped, out for delivery, delivered, problems, new delivery date"),
    KEY("Key moments only", "Out for delivery, delivered, ready for pickup, problems"),
}

data class NotificationSettings(
    val level: NotifyLevel = NotifyLevel.STATUS,
    /** Android 16+: a live card (status-bar chip, lock screen) while a parcel is out for delivery. */
    val liveUpdates: Boolean = true,
    val quietHours: Boolean = false,
    /** Minutes after midnight. */
    val quietStart: Int = 22 * 60,
    val quietEnd: Int = 7 * 60,
    /** The "due today" notification each morning ([MorningSummary]). */
    val morningSummary: Boolean = true,
)

/** Decides which notification channel an alert goes to, and whether it reaches the watch. */
enum class AlertKind { KEY, PROBLEM, MINOR }

/**
 * [dateMovedFrom] is the day it was expected before, set only when the expected day moving is the
 * alert's whole reason: the notification then says so instead of giving the status.
 */
data class Alert(val delivery: Delivery, val kind: AlertKind, val dateMovedFrom: LocalDate? = null)

/** An alert's words: [line] for the collapsed view and the watch, [expanded] when it's opened out. */
data class AlertText(val line: String, val expanded: String)

object NotificationRules {
    private val KEY_STATUSES = setOf(
        DeliveryStatus.OUT_FOR_DELIVERY, DeliveryStatus.DELIVERED, DeliveryStatus.READY_FOR_PICKUP,
    )
    private val PROBLEM_STATUSES = setOf(DeliveryStatus.FAILED_ATTEMPT, DeliveryStatus.EXCEPTION)

    /** Journey bar: label created → in transit → out for delivery → delivered. */
    const val JOURNEY_MAX = 300
    val JOURNEY_POINTS = listOf(100, 200)

    fun alertFor(old: Delivery, new: Delivery, level: NotifyLevel, today: LocalDate = LocalDate.now()): Alert? {
        val statusChanged = old.status != new.status
        val newEvent = new.latestEvent != null && new.latestEvent != old.latestEvent
        // A missed delivery is a problem as soon as the carrier's words say so: Parcel's status can
        // still be "In transit" then (Ric's parcel, 11 Dec 2026), which is no news at most levels.
        val missed = newEvent && new.status != DeliveryStatus.DELIVERED && NextSteps.saysMissed(new.latestEvent?.text.orEmpty())
        // Parcel catching up with a miss already told says nothing new.
        val caughtUp = statusChanged && !newEvent && new.status == DeliveryStatus.FAILED_ATTEMPT && NextSteps.looksMissed(old)
        if ((statusChanged || newEvent) && !caughtUp) {
            val kind = when {
                statusChanged && new.status in PROBLEM_STATUSES -> AlertKind.PROBLEM
                missed -> AlertKind.PROBLEM
                statusChanged && new.status in KEY_STATUSES -> AlertKind.KEY
                else -> AlertKind.MINOR
            }
            val wanted = when (level) {
                NotifyLevel.ALL -> true
                NotifyLevel.STATUS -> statusChanged || missed
                NotifyLevel.KEY -> kind != AlertKind.MINOR
            }
            if (wanted) return Alert(new, kind)
        }
        // Nothing above to tell: a moved date is still news (Tuesday became Thursday, often with no
        // scan at all), though not a key moment.
        if (level == NotifyLevel.KEY) return null
        return expectedDayMovedFrom(old, new, today)?.let { Alert(new, AlertKind.MINOR, dateMovedFrom = it) }
    }

    /**
     * The day [old] was expected, when [new] is expected on a different one. Null for a new time on
     * the same day (carriers adjust windows often: too noisy), for a date appearing or going, and
     * once it's delivered. Nor for falling back to Parcel's unchanged date because the update that
     * gave a redelivery's day ([WordedDay]) has gone: some carriers only pass on their latest one.
     */
    private fun expectedDayMovedFrom(old: Delivery, new: Delivery, today: LocalDate): LocalDate? {
        if (new.status == DeliveryStatus.DELIVERED) return null
        val was = old.expected(today)?.day ?: return null
        val now = new.expected(today)?.day ?: return null
        val parcelMoved = old.expectedStart?.dateTime?.toLocalDate() != new.expectedStart?.dateTime?.toLocalDate()
        if (!parcelMoved && WordedDay.day(new, today) == null) return null
        return was.takeIf { it != now }
    }

    /**
     * The live card makes a minor alert for the same parcel redundant. Not a moved date, though: the
     * card only shows a time for today, so "not today after all" would otherwise go unsaid.
     */
    fun liveCardCovers(alert: Alert): Boolean = alert.kind == AlertKind.MINOR && alert.dateMovedFrom == null

    /** Changes worth telling the user about. New deliveries were added by the user, so they're skipped. */
    fun alerts(previous: List<Delivery>, current: List<Delivery>, level: NotifyLevel, muted: Set<String>): List<Alert> {
        val before = previous.associateBy { it.id }
        return current.mapNotNull { d ->
            if (d.id in muted) null else before[d.id]?.let { alertFor(it, d, level) }
        }
    }

    /**
     * Google reserves Live Updates for things happening right now (like food delivery), not
     * general parcel tracking, so only a parcel that is actually out for delivery gets one. Not once
     * it was missed, even while Parcel still says it's out.
     */
    fun wantsLiveUpdate(d: Delivery): Boolean = d.status == DeliveryStatus.OUT_FOR_DELIVERY && !NextSteps.looksMissed(d)

    /** Where the van sits on the live card's bar, and where the delivery window opens on it (if shown). */
    data class LiveBar(val progress: Int, val windowOpens: Int?)

    /** The last third of the bar: out for delivery. */
    private const val ROUND_START = 200

    /** Only "delivered" fills the bar, so the van stops this far short of the end. */
    private const val SHORT_OF_END = 6

    /**
     * Out for delivery with a time for today ([timeToday]): the last third of the bar runs from the first scan
     * today (or [RefreshPlanner.LEAD_HOURS] before the time, if there's none) to the end of the
     * window, so the van creeps towards the end as the time nears. A dot marks where the window
     * opens. Otherwise the van sits at its usual place for the status ([journeyProgress]).
     */
    fun liveBar(d: Delivery, now: LocalDateTime): LiveBar {
        val usual = LiveBar(journeyProgress(d.status), null)
        if (d.status != DeliveryStatus.OUT_FOR_DELIVERY) return usual
        val today = now.toLocalDate()
        val time = timeToday(d, today) ?: return usual
        val opens = time.start
        val closes = time.end ?: opens
        val firstScanToday = d.events.mapNotNull { DateParse.parse(it.date) }
            .filter { it.hasTime && it.dateTime.toLocalDate() == today }
            .minOfOrNull { it.dateTime }
        // At least half an hour of bar, even when the first scan came just before the time.
        val start = minOf(firstScanToday ?: opens.minusHours(RefreshPlanner.LEAD_HOURS), closes.minusMinutes(30))
        val span = Duration.between(start, closes).toMinutes().toDouble()
        fun at(t: LocalDateTime): Int =
            ROUND_START + Math.round((JOURNEY_MAX - ROUND_START) * Duration.between(start, t).toMinutes() / span).toInt()
        val progress = at(now).coerceIn(ROUND_START, JOURNEY_MAX - SHORT_OF_END)
        // The window's opening, when it's a window and falls clear of the bar's other marks.
        val dot = if (closes > opens) at(opens).takeIf { it in (ROUND_START + 5)..(JOURNEY_MAX - 5) } else null
        return LiveBar(progress, dot)
    }

    fun journeyProgress(status: DeliveryStatus): Int = when (status) {
        DeliveryStatus.INFO_RECEIVED, DeliveryStatus.NOT_FOUND -> 40
        DeliveryStatus.OUT_FOR_DELIVERY -> 250
        DeliveryStatus.DELIVERED -> JOURNEY_MAX
        else -> 150
    }

    fun inQuietHours(now: LocalTime, s: NotificationSettings): Boolean {
        if (!s.quietHours || s.quietStart == s.quietEnd) return false
        val minute = now.hour * 60 + now.minute
        return if (s.quietStart < s.quietEnd) minute >= s.quietStart && minute < s.quietEnd
        else minute >= s.quietStart || minute < s.quietEnd // spans midnight, e.g. 22:00–07:00
    }

    /** [t], or the end of the quiet hours it falls in: background checks pause until then. */
    fun outsideQuietHours(t: LocalDateTime, s: NotificationSettings): LocalDateTime {
        if (!inQuietHours(t.toLocalTime(), s)) return t
        val end = t.toLocalDate().atTime(s.quietEnd / 60, s.quietEnd % 60)
        return if (end > t) end else end.plusDays(1)
    }

    // ---- Short text for small spaces (collapsed notification, watch, status-bar chip) ----

    fun clock(t: LocalDateTime, is24Hour: Boolean): String =
        if (is24Hour) t.format(DateTimeFormatter.ofPattern("HH:mm"))
        else t.format(DateTimeFormatter.ofPattern("h:mma", Locale.UK)).lowercase().replace(":00", "")

    /** When it's due today: a time, maybe a window, and whether it was read from the latest update's wording. */
    data class TimeToday(val start: LocalDateTime, val end: LocalDateTime?, val inLatestUpdate: Boolean = false) {
        /** "2–4pm", "14:00–16:00" or "2pm". */
        fun label(is24Hour: Boolean): String {
            val from = clock(start, is24Hour)
            val to = end?.let { clock(it, is24Hour) } ?: return from
            // "2pm–4pm" reads better as "2–4pm".
            val suffix = listOf("am", "pm").firstOrNull { from.endsWith(it) && to.endsWith(it) }
            return if (suffix != null) "${from.removeSuffix(suffix)}–$to" else "$from–$to"
        }
    }

    /** Statuses where a window in the update wording means when it'll arrive (not opening hours). */
    private val WORDING_STATUSES = setOf(DeliveryStatus.OUT_FOR_DELIVERY, DeliveryStatus.IN_TRANSIT)

    /**
     * Parcel's own time for today; failing that, while on its way, a window in today's update wording,
     * newest first ("Your parcel will be with you today between 11:23 and 12:23"). Null when neither
     * has one, when Parcel expects it another day, or when a newer update today moves it to another
     * day ("now arriving tomorrow").
     */
    fun timeToday(d: Delivery, today: LocalDate): TimeToday? {
        val expected = d.expected(today)
        expected?.start?.takeIf { it.hasTime && it.dateTime.toLocalDate() == today }?.let { start ->
            val end = expected.end?.takeIf { it.hasTime && it.dateTime.toLocalDate() == today && it.dateTime > start.dateTime }
            return TimeToday(start.dateTime, end?.dateTime)
        }
        if (d.status !in WORDING_STATUSES) return null
        // It's due on a later day: the wording's window is likely about that day too.
        if (expected?.day?.isAfter(today) == true) return null
        for ((i, e) in d.events.withIndex()) {
            if (DateParse.parse(e.date)?.dateTime?.toLocalDate() != today) continue
            if (TimeInText.namesAnotherDay(e.text, today)) return null
            val w = TimeInText.windowIn(e.text) ?: continue
            return TimeToday(today.atTime(w.start), w.end?.let(today::atTime), inLatestUpdate = i == 0)
        }
        return null
    }

    /** "2–4pm", "14:00–16:00" or "2pm" when there's a time for today ([timeToday]); null otherwise. */
    fun timeWindowToday(d: Delivery, today: LocalDate, is24Hour: Boolean): String? = timeToday(d, today)?.label(is24Hour)

    /** "2–4pm", "due today", "due tomorrow", "due Thu 12 Nov"; null when unknown or delivered. */
    fun expectedShort(d: Delivery, today: LocalDate, is24Hour: Boolean): String? {
        if (d.status == DeliveryStatus.DELIVERED) return null
        timeWindowToday(d, today, is24Hour)?.let { return it }
        val date = d.expected(today)?.day ?: return null
        return when {
            date == today -> "due today"
            date == today.plusDays(1) -> "due tomorrow"
            date.isAfter(today) -> "due " + date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
            else -> null // estimate has passed; don't repeat a stale date
        }
    }

    /** First line on the phone and watch: "Out for delivery · 2–4pm". */
    fun headline(d: Delivery, today: LocalDate, is24Hour: Boolean): String =
        listOfNotNull(NextSteps.shownStatus(d).label, expectedShort(d, today, is24Hour)).joinToString(" · ")

    /**
     * What an alert says. Usually the [headline], then the latest update and the estimate when
     * expanded. For a moved date ([Alert.dateMovedFrom]): "Now expected Thu 10 Dec", and expanded,
     * that with any time, "Was Tue 8 Dec" and the latest update.
     */
    fun alertText(alert: Alert, today: LocalDate, is24Hour: Boolean): AlertText {
        val d = alert.delivery
        val update = d.latestEvent
            ?.let { e -> listOfNotNull(e.text.takeIf { it.isNotBlank() }, e.location).joinToString(" · ") }
            ?.takeIf { it.isNotBlank() }
        val expected = Dates.expectedText(d, today)?.takeIf { d.status != DeliveryStatus.DELIVERED }
        val newDay = d.expected(today)?.day
        if (alert.dateMovedFrom != null && newDay != null) {
            val line = "Now expected ${Dates.dayName(newDay, today)}"
            // The full estimate (time, or a range of days) takes the first line's place, so the date is said once.
            val full = expected?.takeIf { it.startsWith("Expected") }?.let { "Now " + it.replaceFirstChar(Char::lowercase) } ?: line
            val was = "Was ${Dates.dayName(alert.dateMovedFrom, today)}"
            return AlertText(line, listOfNotNull(full, was, update).joinToString("\n"))
        }
        val line = headline(d, today, is24Hour)
        // Expanded, the update shows below: don't give a window it already states twice.
        val first = if (timeToday(d, today)?.inLatestUpdate == true) NextSteps.shownStatus(d).label else line
        return AlertText(line, listOfNotNull(first, update, expected).joinToString("\n"))
    }

    /** Status-bar chip for [time] ([timeToday]): Android shows up to about 7 characters. */
    fun chipText(time: TimeToday?, is24Hour: Boolean): String {
        val window = time?.label(is24Hour) ?: return "Today"
        // Too long for the chip ("10:30–11:30am"): show just the start ("10:30am").
        return if (window.length <= 7) window else clock(time.start, is24Hour)
    }
}
