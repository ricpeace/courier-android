package com.ricmakepeace.courier.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class RefreshInterval(val minutes: Long, val label: String) {
    MINUTES_15(15, "Every 15 minutes"),
    MINUTES_30(30, "Every 30 minutes"),
    HOURLY(60, "Every hour"),
    HOURS_2(120, "Every 2 hours"),
    HOURS_4(240, "Every 4 hours"),
    DAILY(24 * 60, "Daily");

    /** Smart mode only makes sense when the normal gap is an hour or more. */
    val allowsSmart: Boolean get() = minutes >= 60
}

data class RefreshSettings(
    val interval: RefreshInterval = RefreshInterval.MINUTES_15,
    /** Time of the daily check, in minutes after midnight. */
    val dailyMinuteOfDay: Int = 8 * 60,
    val smart: Boolean = false,
) {
    val smartActive: Boolean get() = smart && interval.allowsSmart
    val dailyTime: LocalTime get() = LocalTime.of(dailyMinuteOfDay / 60, dailyMinuteOfDay % 60)
}

/**
 * Decides when the next background check runs.
 *
 * Smart mode watches a delivery closely (every 15 minutes) while it is out for delivery, or
 * from 3 hours before its expected time until an hour after. When Parcel only gives a date
 * (or a window spread over several days), it watches 05:00–22:00 on each of those days.
 * Once nothing is due it falls back to the normal schedule.
 */
object RefreshPlanner {
    const val CLOSE_WATCH_MINUTES = 15L
    const val LEAD_HOURS = 3L
    private const val GRACE_HOURS = 1L
    private val DAY_START = LocalTime.of(5, 0)
    private val DAY_END = LocalTime.of(22, 0)
    private const val MAX_DAYS = 7

    /** The periods in which [d] is worth checking every 15 minutes. */
    fun watchPeriods(d: Delivery, today: LocalDate): List<ClosedRange<LocalDateTime>> {
        val expected = d.expected(today) ?: return emptyList()
        val (start, end) = expected
        val startDay = expected.day
        val endDay = (end?.dateTime?.toLocalDate() ?: startDay).coerceAtLeast(startDay)

        if (start.hasTime && endDay == startDay) {
            val until = when {
                end == null -> start.dateTime
                end.hasTime -> end.dateTime.coerceAtLeast(start.dateTime)
                else -> startDay.atTime(DAY_END)
            }
            return listOf(start.dateTime.minusHours(LEAD_HOURS)..until.plusHours(GRACE_HOURS))
        }
        return generateSequence(startDay) { it.plusDays(1) }
            .takeWhile { it <= endDay }
            .take(MAX_DAYS)
            .map { it.atTime(DAY_START)..it.atTime(DAY_END) }
            .toList()
    }

    fun needsCloseWatch(d: Delivery, now: LocalDateTime): Boolean = when (d.status) {
        DeliveryStatus.DELIVERED -> false
        DeliveryStatus.OUT_FOR_DELIVERY -> true
        else -> watchPeriods(d, now.toLocalDate()).any { now in it }
    }

    /**
     * When the next check should happen. [lastChecked] is the last call to Parcel, from the app
     * or the background and whether or not it worked: a manual refresh pushes the next background
     * check back, and a failing check waits for the normal gap instead of retrying straight away.
     * Nothing is planned before [notBefore] (Parcel's "too many requests" cooldown), smart mode included.
     * Nor after [notAfter] when it's set: the morning summary's time ([MorningSummary.nextAt]), so a
     * check is there to post it. That's one extra check a day at most, and it still keeps to the cooldown.
     */
    fun nextCheckAt(
        settings: RefreshSettings,
        deliveries: List<Delivery>,
        lastChecked: LocalDateTime?,
        now: LocalDateTime,
        notBefore: LocalDateTime? = null,
        notAfter: LocalDateTime? = null,
    ): LocalDateTime {
        val planned = plan(settings, deliveries, lastChecked, now).let { if (notAfter != null && notAfter < it) notAfter else it }
        return if (notBefore != null && notBefore > planned) notBefore else planned
    }

    private fun plan(
        settings: RefreshSettings,
        deliveries: List<Delivery>,
        lastChecked: LocalDateTime?,
        now: LocalDateTime,
    ): LocalDateTime {
        val from = lastChecked ?: now
        val regular = if (settings.interval == RefreshInterval.DAILY) nextDaily(settings.dailyTime, from)
        else lastChecked?.plusMinutes(settings.interval.minutes) ?: now
        if (!settings.smartActive) return regular

        val pending = deliveries.filter { it.status != DeliveryStatus.DELIVERED }
        if (pending.any { needsCloseWatch(it, now) }) {
            return minOf(regular, from.plusMinutes(CLOSE_WATCH_MINUTES))
        }
        // Wake up in time for the next delivery that becomes due, even if the normal check is later.
        val nextWatch = pending.flatMap { watchPeriods(it, now.toLocalDate()) }.map { it.start }.filter { it > now }.minOrNull()
        return if (nextWatch != null) minOf(regular, nextWatch) else regular
    }

    private fun nextDaily(time: LocalTime, after: LocalDateTime): LocalDateTime {
        val sameDay = after.toLocalDate().atTime(time)
        return if (sameDay > after) sameDay else sameDay.plusDays(1)
    }
}
