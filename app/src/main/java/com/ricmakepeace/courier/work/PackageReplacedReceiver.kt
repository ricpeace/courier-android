package com.ricmakepeace.courier.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ricmakepeace.courier.data.DeliveryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Installing a new build over the old one (e.g. `adb install -r`) stops the app, which can drop
 * the planned background check until the app is next opened. This re-plans it straight away.
 */
class PackageReplacedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val repo = DeliveryRepository.get(app)
                if (RefreshWorker.checksAreOn(repo.apiKey != null, repo.notificationsEnabled)) RefreshWorker.schedule(app)
            } catch (_: Exception) {
                // The app re-plans on its next start anyway.
            } finally {
                pending.finish()
            }
        }
    }
}
