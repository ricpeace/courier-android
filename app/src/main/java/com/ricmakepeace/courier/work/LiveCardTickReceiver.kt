package com.ricmakepeace.courier.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.ricmakepeace.courier.data.DeliveryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Redraws the live cards from the saved list every few minutes while a card's bar is still moving
 * towards its delivery time ([com.ricmakepeace.courier.data.NotificationRules.liveBar]), so the
 * van creeps along between background checks. It fetches nothing (no Parcel quota) and the alarm
 * doesn't wake the phone: it fires the next time the phone is awake anyway.
 */
class LiveCardTickReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                // A receiver has 10 s; a redraw that can't finish inside that waits for the next check.
                withTimeoutOrNull(TIMEOUT_MS) {
                    Notifier.syncLiveUpdates(app, DeliveryRepository.get(app).cachedDeliveries().orEmpty())
                }
            } catch (_: Exception) {
                // The next background check redraws the cards anyway.
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val TICK_MINUTES = 5L
        private const val TIMEOUT_MS = 5_000L

        /** Sets the next redraw if [due], else cancels any. Setting it again replaces the last one. */
        fun plan(context: Context, due: Boolean) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            val tick = PendingIntent.getBroadcast(
                context, 0, Intent(context, LiveCardTickReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            // Inexact and not a wake-up: no permission needed, and no battery spent while the screen is off.
            if (due) alarms.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + TICK_MINUTES * 60_000, tick)
            else alarms.cancel(tick)
        }
    }
}
