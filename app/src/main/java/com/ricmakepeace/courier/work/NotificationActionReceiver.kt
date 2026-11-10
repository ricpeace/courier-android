package com.ricmakepeace.courier.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ricmakepeace.courier.data.DeliveryRepository

/** Handles the notification buttons (also when tapped on the watch) and swiped-away live cards. */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val repo = DeliveryRepository.get(context)
        when (intent.action) {
            ACTION_MUTE -> {
                repo.setMuted(id, true)
                Notifier.cancelFor(context, id)
            }
            ACTION_STOP_LIVE -> {
                repo.dismissLive(id)
                Notifier.cancelLive(context, id)
            }
            ACTION_LIVE_DISMISSED -> repo.dismissLive(id)
        }
    }

    companion object {
        const val ACTION_MUTE = "com.ricmakepeace.courier.MUTE"
        const val ACTION_STOP_LIVE = "com.ricmakepeace.courier.STOP_LIVE"
        const val ACTION_LIVE_DISMISSED = "com.ricmakepeace.courier.LIVE_DISMISSED"
        const val EXTRA_ID = "delivery_id"
    }
}
