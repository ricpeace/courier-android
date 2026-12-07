package com.ricmakepeace.courier.data

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class NotifyLevel(val label: String, val detail: String) {
    ALL("Every tracking update", "Each scan the carrier records"),
    STATUS("Status changes", "Shipped, out for delivery, delivered, problems"),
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
)

/** Decides which notification channel an alert goes to, and whether it reaches the watch. */
enum class AlertKind { KEY, PROBLEM, MINOR }

data class Alert(val delivery: Delivery, val kind: AlertKind)

object NotificationRules {
    private val KEY_STATUSES = setOf(
        DeliveryStatus.OUT_FOR_DELIVERY, DeliveryStatus.DELIVERED, DeliveryStatus.READY_FOR_PICKUP,
    )
    private val PROBLEM_STATUSES = setOf(DeliveryStatus.FAILED_ATTEMPT, DeliveryStatus.EXCEPTION)

    /** Journey bar: label created → in transit → out for delivery → delivered. */
    const val JOURNEY_MAX = 300
    val JOURNEY_POINTS = listOf(100, 200)

    fun alertFor(old: Delivery, new: Delivery, level: NotifyLevel): Alert? {
        val statusChanged = old.status != new.status
        val newEvent = new.latestEvent != null && new.latestEvent != old.latestEvent
        if (!statusChanged && !newEvent) return null
        val kind = when {
            statusChanged && new.status in PROBLEM_STATUSES -> AlertKind.PROBLEM
            statusChanged && new.status in KEY_STATUSES -> AlertKind.KEY
            else -> AlertKind.MINOR
        }
        val wanted = when (level) {
            NotifyLevel.ALL -> true
            NotifyLevel.STATUS -> statusChanged
            NotifyLevel.KEY -> kind != AlertKind.MINOR
        }
        return if (wanted) Alert(new, kind) else null
    }

    /** Changes worth telling the user about. New deliveries were added by the user, so they're skipped. */
    fun alerts(previous: List<Delivery>, current: List<Delivery>, level: NotifyLevel, muted: Set<String>): List<Alert> {
        val before = previous.associateBy { it.id }
        return current.mapNotNull { d ->
            if (d.id in muted) null else before[d.id]?.let { alertFor(it, d, level) }
        }
    }

    /**
     * Google reserves Live Updates for things happening right now (like food delivery), not
     * general parcel tracking, so only a parcel that is actually out for delivery gets one.
     */
    fun wantsLiveUpdate(d: Delivery): Boolean = d.status == DeliveryStatus.OUT_FOR_DELIVERY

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

    /** When it's due today: a time, maybe a window, and the update it was read from (null: Parcel's own). */
    data class TimeToday(val start: LocalDateTime, val end: LocalDateTime?, val fromUpdate: String?)

    /** Statuses where a window in the update wording means when it'll arrive (not opening hours). */
    private val WORDING_STATUSES = setOf(DeliveryStatus.OUT_FOR_DELIVERY, DeliveryStatus.IN_TRANSIT)

    /**
     * Parcel's own time for today; failing that, while on its way, a window in today's update wording,
     * newest first ("Your parcel will be with you today between 11:23 and 12:23"). Null when neither
     * has one, when Parcel expects it another day, or when a newer update today moves it to another
     * day ("now arriving tomorrow").
     */
    fun timeToday(d: Delivery, today: LocalDate): TimeToday? {
        d.expectedStart?.takeIf { it.hasTime && it.dateTime.toLocalDate() == today }?.let { start ->
            val end = d.expectedEnd?.takeIf { it.hasTime && it.dateTime.toLocalDate() == today && it.dateTime > start.dateTime }
            return TimeToday(start.dateTime, end?.dateTime, null)
        }
        if (d.status !in WORDING_STATUSES) return null
        // Parcel's estimate is for a later day: the wording's window is likely about that day too.
        if (d.expectedStart?.dateTime?.toLocalDate()?.isAfter(today) == true) return null
        for (e in d.events) {
            if (DateParse.parse(e.date)?.dateTime?.toLocalDate() != today) continue
            if (TimeInText.namesAnotherDay(e.text, today)) return null
            val w = TimeInText.find(e.text, today) ?: continue
            return TimeToday(today.atTime(w.start), w.end?.let(today::atTime), e.text)
        }
        return null
    }

    /** True when today's time was read from the latest update, so showing both would say it twice. */
    fun timeIsInLatestUpdate(d: Delivery, today: LocalDate): Boolean {
        val from = timeToday(d, today)?.fromUpdate ?: return false
        return from == d.latestEvent?.text
    }

    /** "2–4pm", "14:00–16:00" or "2pm" when there's a time for today ([timeToday]); null otherwise. */
    fun timeWindowToday(d: Delivery, today: LocalDate, is24Hour: Boolean): String? {
        val time = timeToday(d, today) ?: return null
        val from = clock(time.start, is24Hour)
        val end = time.end ?: return from
        val to = clock(end, is24Hour)
        // "2pm–4pm" reads better as "2–4pm".
        val suffix = listOf("am", "pm").firstOrNull { from.endsWith(it) && to.endsWith(it) }
        return if (suffix != null) "${from.removeSuffix(suffix)}–$to" else "$from–$to"
    }

    /** "2–4pm", "due today", "due tomorrow", "due Thu 12 Nov"; null when unknown or delivered. */
    fun expectedShort(d: Delivery, today: LocalDate, is24Hour: Boolean): String? {
        if (d.status == DeliveryStatus.DELIVERED) return null
        timeWindowToday(d, today, is24Hour)?.let { return it }
        val date = d.expectedStart?.dateTime?.toLocalDate() ?: return null
        return when {
            date == today -> "due today"
            date == today.plusDays(1) -> "due tomorrow"
            date.isAfter(today) -> "due " + date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
            else -> null // estimate has passed; don't repeat a stale date
        }
    }

    /** First line on the phone and watch: "Out for delivery · 2–4pm". */
    fun headline(d: Delivery, today: LocalDate, is24Hour: Boolean): String =
        listOfNotNull(d.status.label, expectedShort(d, today, is24Hour)).joinToString(" · ")

    /** Status-bar chip: Android shows up to about 7 characters. */
    fun chipText(d: Delivery, today: LocalDate, is24Hour: Boolean): String {
        val window = timeWindowToday(d, today, is24Hour) ?: return "Today"
        if (window.length <= 7) return window
        // Too long for the chip ("10:30–11:30am"): show just the start ("10:30am").
        val start = timeToday(d, today)?.start ?: return window
        return clock(start, is24Hour)
    }
}
