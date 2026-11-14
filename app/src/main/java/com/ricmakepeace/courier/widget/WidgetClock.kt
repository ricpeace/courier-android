package com.ricmakepeace.courier.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZonedDateTime
import java.util.TimeZone

/**
 * Keeps the widget's relative dates right ("Today" becomes "Yesterday" at midnight) without the
 * exact-alarm permission and without waking the phone: an inexact, non-waking alarm a minute after
 * local midnight (delivered when the phone is next awake, i.e. before anyone sees the widget).
 * Changes to the time, time zone or language redraw it straight away ([WidgetClockReceiver]).
 * None of this reads from Parcel.
 */
internal object WidgetClock {
    const val ACTION_MIDNIGHT = "com.ricmakepeace.courier.widget.MIDNIGHT"

    /** Android stretches shorter windows to 10 minutes anyway. */
    private const val WINDOW_MS = 10 * 60_000L

    /**
     * A minute after the next local midnight after [now], in [now]'s zone. Where the clocks jump
     * at midnight (the day starts at 01:00), that's 01:01.
     */
    fun nextRedraw(now: ZonedDateTime): ZonedDateTime =
        now.toLocalDate().plusDays(1).atStartOfDay(now.zone).plusMinutes(1)

    /** (Re)sets the alarm for just after the coming midnight. Idempotent: the same alarm is replaced. */
    fun scheduleNextMidnight(context: Context, now: ZonedDateTime = ZonedDateTime.now()) {
        val next = nextRedraw(now)
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { alarms.setWindow(AlarmManager.RTC, next.toInstant().toEpochMilli(), WINDOW_MS, intent(context)) }
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(intent(context))
    }

    /**
     * The zone to make the default after a time-zone change: the broadcast's [id], or null (Java
     * then reads the system's zone again) when it's missing or unknown, rather than the GMT
     * [TimeZone.getTimeZone] gives for an id it doesn't know.
     */
    fun zoneFor(id: String?): TimeZone? =
        id?.let { TimeZone.getTimeZone(it) }?.takeIf { it.id == id }

    /** The broadcasts [WidgetClockReceiver] acts on: our midnight alarm and the system's clock changes. */
    fun isRelevant(action: String?): Boolean = action in setOf(
        ACTION_MIDNIGHT,
        Intent.ACTION_TIME_CHANGED,
        Intent.ACTION_TIMEZONE_CHANGED,
        Intent.ACTION_LOCALE_CHANGED,
    )

    private fun intent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, WidgetClockReceiver::class.java).setAction(ACTION_MIDNIGHT),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** Midnight, and the system's time, time zone and language changes: redraws the widget (which re-arms midnight). */
class WidgetClockReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (!WidgetClock.isRelevant(intent.action)) return
        if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
            // This process may still have the old zone cached: take the new one now, so both the
            // redraw and the re-armed midnight alarm use it.
            // (Before Android 11 there's no public extra; null makes Java read the system's zone again.)
            val id = if (Build.VERSION.SDK_INT >= 30) intent.getStringExtra(Intent.EXTRA_TIMEZONE) else null
            TimeZone.setDefault(WidgetClock.zoneFor(id))
        }
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                // A receiver has 10 s; a redraw that can't finish well inside that waits for the next update.
                withTimeoutOrNull(REDRAW_TIMEOUT_MS) { CourierWidgets.updateAll(app) }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val REDRAW_TIMEOUT_MS = 5_000L
    }
}
