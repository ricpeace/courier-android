package com.ricmakepeace.courier.work

import com.ricmakepeace.courier.data.ApiException
import com.ricmakepeace.courier.data.NotificationRules
import com.ricmakepeace.courier.data.NotificationSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ClockChangeReceiverTest {
    @Test fun handlesOnlyClockAndZoneChanges() {
        assertTrue(ClockChangeReceiver.handles("android.intent.action.TIMEZONE_CHANGED"))
        assertTrue(ClockChangeReceiver.handles("android.intent.action.TIME_SET"))
        assertFalse(ClockChangeReceiver.handles("android.intent.action.LOCALE_CHANGED"))
        assertFalse(ClockChangeReceiver.handles(null))
    }

    @Test fun aRejectedKeyTurnsChecksOff() {
        assertFalse(RefreshWorker.checksAreOn(hasApiKey = true, notificationsEnabled = true, widgetPlaced = true, keyRejected = true))
    }

    @Test fun aRejectionIsAnnouncedOnlyOnce() {
        val refused = ApiException("No.", keyRejected = true)
        assertTrue(RefreshWorker.isNewRejection(wasRejected = false, error = refused))
        assertFalse(RefreshWorker.isNewRejection(wasRejected = true, error = refused))
        assertFalse(RefreshWorker.isNewRejection(wasRejected = false, error = ApiException("Server error.")))
    }

    @Test fun checksAreOnWithAKeyAndNotificationsOrAWidget() {
        assertTrue(RefreshWorker.checksAreOn(hasApiKey = true, notificationsEnabled = true, widgetPlaced = false))
        assertTrue(RefreshWorker.checksAreOn(hasApiKey = true, notificationsEnabled = false, widgetPlaced = true))
        assertTrue(RefreshWorker.checksAreOn(hasApiKey = true, notificationsEnabled = true, widgetPlaced = true))
        assertFalse("nothing to tell and nothing to keep fresh",
            RefreshWorker.checksAreOn(hasApiKey = true, notificationsEnabled = false, widgetPlaced = false))
    }

    @Test fun checksAreNeverOnWithoutAKey() {
        for (notifications in listOf(true, false)) for (widget in listOf(true, false)) {
            assertFalse(RefreshWorker.checksAreOn(hasApiKey = false, notificationsEnabled = notifications, widgetPlaced = widget))
        }
    }

    private val overnight = NotificationSettings(quietHours = true, quietStart = 22 * 60, quietEnd = 7 * 60)
    private val night = LocalDateTime.parse("2026-11-11T03:30")

    @Test fun quietHoursPauseChecksWhileNotificationsAreOn() {
        val seen = RefreshWorker.quietHoursForChecks(overnight, notificationsEnabled = true)
        assertEquals(overnight, seen)
        assertTrue(NotificationRules.inQuietHours(night.toLocalTime(), seen))
        assertEquals(LocalDateTime.parse("2026-11-11T07:00"), NotificationRules.outsideQuietHours(night, seen))
    }

    @Test fun widgetOnlyChecksIgnoreQuietHoursLeftSwitchedOn() {
        val seen = RefreshWorker.quietHoursForChecks(overnight, notificationsEnabled = false)
        assertFalse(NotificationRules.inQuietHours(night.toLocalTime(), seen))
        assertEquals(night, NotificationRules.outsideQuietHours(night, seen))
        // Only the switch is ignored: the saved times come back unchanged when notifications do.
        assertEquals(overnight.copy(quietHours = false), seen)
    }
}
