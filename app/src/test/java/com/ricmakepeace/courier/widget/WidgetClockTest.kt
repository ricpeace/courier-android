package com.ricmakepeace.courier.widget

import android.content.Intent
import com.ricmakepeace.courier.data.TimeZones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class WidgetClockTest {

    private fun at(text: String, zone: String) = ZonedDateTime.of(LocalDateTime.parse(text), ZoneId.of(zone))

    @Test fun nextRedrawIsAMinuteAfterTheComingMidnight() {
        assertEquals(at("2026-11-17T00:01", "Europe/London"), WidgetClock.nextRedraw(at("2026-11-16T10:42", "Europe/London")))
        assertEquals(at("2026-11-17T00:01", "Europe/London"), WidgetClock.nextRedraw(at("2026-11-16T23:59:59", "Europe/London")))
        assertEquals(at("2026-11-18T00:01", "Europe/London"), WidgetClock.nextRedraw(at("2026-11-17T00:00", "Europe/London")))
    }

    @Test fun acrossDaylightSavingChanges() {
        // Clocks go forward at 01:00 on 29 March: midnight still exists, the night is an hour shorter.
        val spring = WidgetClock.nextRedraw(at("2026-03-28T12:00", "Europe/London"))
        assertEquals(at("2026-03-29T00:01", "Europe/London"), spring)
        // Back at 02:00 on 25 October: the day before still ends at midnight.
        val autumn = WidgetClock.nextRedraw(at("2026-10-25T01:30", "Europe/London").withEarlierOffsetAtOverlap())
        assertEquals(at("2026-10-26T00:01", "Europe/London"), autumn)
        assertEquals(Duration.ofHours(23).plusMinutes(31), Duration.between(at("2026-10-25T01:30", "Europe/London").withEarlierOffsetAtOverlap(), autumn))
    }

    @Test fun whereTheClocksJumpAtMidnightTheDayStartsLater() {
        // Cuba springs forward at midnight (8 March 2026): there is no 00:00, the day starts at 01:00.
        val next = WidgetClock.nextRedraw(at("2026-03-07T20:00", "America/Havana"))
        assertEquals(LocalDateTime.parse("2026-03-08T01:01"), next.toLocalDateTime())
    }

    @Test fun anUnknownZoneFallsBackToTheSystemsNotGmt() {
        assertEquals("Europe/Paris", TimeZones.zoneFor("Europe/Paris")?.id)
        assertEquals("GMT", TimeZones.zoneFor("GMT")?.id)
        assertNull(TimeZones.zoneFor("Mars/Olympus_Mons"))
        assertNull(TimeZones.zoneFor(null))
    }

    @Test fun theReceiverOnlyActsOnClockBroadcasts() {
        for (action in listOf(WidgetClock.ACTION_MIDNIGHT, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_LOCALE_CHANGED)) {
            assertTrue(action, WidgetClock.isRelevant(action))
        }
        for (action in listOf(null, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_DATE_CHANGED, "com.example.SPOOF")) {
            assertFalse("$action", WidgetClock.isRelevant(action))
        }
    }
}
