package com.ricmakepeace.courier

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.parseDeliveries
import com.ricmakepeace.courier.work.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * Debug builds only. Replays files/before.json → files/after.json through the notifier, so
 * notifications can be tested without calling Parcel:
 *   adb shell am broadcast -n com.ricmakepeace.courier/.DebugNotifyReceiver
 * Add `--ez clear true` to remove every notification the app has posted.
 * Add `--ez summary true` to post the morning "due today" summary from files/after.json now,
 * whatever the time and even if today's has been sent (dates in the file must include today):
 *   adb shell am broadcast -n com.ricmakepeace.courier/.DebugNotifyReceiver --ez summary true
 * Add `--ez rejected true` to post the "Parcel rejected the API key" notice.
 */
class DebugNotifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                if (intent.getBooleanExtra("clear", false)) {
                    Notifier.cancelAll(context)
                    return@launch
                }
                if (intent.getBooleanExtra("rejected", false)) {
                    Notifier.onKeyRejected(context)
                    return@launch
                }
                val after = parseDeliveries(File(context.filesDir, "after.json").readText())
                if (intent.getBooleanExtra("summary", false)) {
                    Notifier.postMorningSummary(context, after, DeliveryRepository.get(context).mutedDeliveries)
                    return@launch
                }
                val before = parseDeliveries(File(context.filesDir, "before.json").readText())
                Notifier.onRefreshed(context, before, after)
            } finally {
                pending.finish()
            }
        }
    }
}
