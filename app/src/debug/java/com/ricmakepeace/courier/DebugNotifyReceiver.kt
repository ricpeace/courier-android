package com.ricmakepeace.courier

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
                val before = parseDeliveries(File(context.filesDir, "before.json").readText())
                val after = parseDeliveries(File(context.filesDir, "after.json").readText())
                Notifier.onRefreshed(context, before, after)
            } finally {
                pending.finish()
            }
        }
    }
}
