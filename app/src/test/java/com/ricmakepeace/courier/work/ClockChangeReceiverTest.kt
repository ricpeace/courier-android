package com.ricmakepeace.courier.work

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockChangeReceiverTest {
    @Test fun handlesOnlyClockAndZoneChanges() {
        assertTrue(ClockChangeReceiver.handles("android.intent.action.TIMEZONE_CHANGED"))
        assertTrue(ClockChangeReceiver.handles("android.intent.action.TIME_SET"))
        assertFalse(ClockChangeReceiver.handles("android.intent.action.LOCALE_CHANGED"))
        assertFalse(ClockChangeReceiver.handles(null))
    }

    @Test fun checksAreOnlyOnWithKeyAndNotifications() {
        assertTrue(RefreshWorker.checksAreOn(hasApiKey = true, notificationsEnabled = true))
        assertFalse(RefreshWorker.checksAreOn(hasApiKey = false, notificationsEnabled = true))
        assertFalse(RefreshWorker.checksAreOn(hasApiKey = true, notificationsEnabled = false))
        assertFalse(RefreshWorker.checksAreOn(hasApiKey = false, notificationsEnabled = false))
    }
}
