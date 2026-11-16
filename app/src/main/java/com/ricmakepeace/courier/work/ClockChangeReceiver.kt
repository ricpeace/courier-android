package com.ricmakepeace.courier.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.TimeZones
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The queued background check has a fixed delay, so after a time-zone or clock change it would
 * run at the old moment ("daily at 08:00" firing at 03:00 after a flight). This plans it again
 * in the new local time, only when checks are switched on. It fetches nothing, so it costs no
 * Parcel quota.
 */
class ClockChangeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (!handles(intent.action)) return
        if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) TimeZones.adoptFrom(intent)
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                // A receiver has 10 s; if planning can't finish well inside that, the next run re-plans anyway.
                withTimeoutOrNull(TIMEOUT_MS) {
                    val repo = DeliveryRepository.get(app)
                    if (RefreshWorker.checksAreOn(repo.apiKey != null, repo.notificationsEnabled)) RefreshWorker.schedule(app)
                }
            } catch (_: Exception) {
                // The app re-plans on its next start anyway.
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TIMEOUT_MS = 5_000L

        fun handles(action: String?): Boolean =
            action == Intent.ACTION_TIMEZONE_CHANGED || action == Intent.ACTION_TIME_CHANGED
    }
}
