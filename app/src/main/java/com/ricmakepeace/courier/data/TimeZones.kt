package com.ricmakepeace.courier.data

import android.content.Intent
import android.os.Build
import java.util.TimeZone

/** Shared by everything that reacts to the phone changing time zone. */
internal object TimeZones {
    /**
     * The zone to make the default after a time-zone change: the broadcast's [id], or null (Java
     * then reads the system's zone again) when it's missing or unknown, rather than the GMT
     * [TimeZone.getTimeZone] gives for an id it doesn't know.
     */
    fun zoneFor(id: String?): TimeZone? =
        id?.let { TimeZone.getTimeZone(it) }?.takeIf { it.id == id }

    /**
     * This process may still have the old zone cached: take the new one from an
     * ACTION_TIMEZONE_CHANGED [intent] now. (Before Android 11 there's no public extra; null
     * makes Java read the system's zone again.)
     */
    fun adoptFrom(intent: Intent) {
        val id = if (Build.VERSION.SDK_INT >= 30) intent.getStringExtra(Intent.EXTRA_TIMEZONE) else null
        TimeZone.setDefault(zoneFor(id))
    }
}
