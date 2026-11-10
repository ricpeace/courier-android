package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class NotificationRulesTest {

    private val today: LocalDate = LocalDate.parse("2026-11-10")

    private fun d(
        status: DeliveryStatus,
        event: String? = "Scan",
        expected: String? = null,
        expectedEnd: String? = null,
        id: String = "1",
    ) = Delivery(
        "rm", "Shoes", status, id,
        listOfNotNull(event?.let { DeliveryEvent(it, "2026-11-10 08:00:00", null, null) }),
        null, expected, expectedEnd, null, null,
    )

    @Test
    fun newScanOnlyNotifiesOnEveryUpdate() {
        val old = d(DeliveryStatus.IN_TRANSIT, "Left depot")
        val new = d(DeliveryStatus.IN_TRANSIT, "Arrived at hub")
        assertEquals(AlertKind.MINOR, NotificationRules.alertFor(old, new, NotifyLevel.ALL)?.kind)
        assertNull(NotificationRules.alertFor(old, new, NotifyLevel.STATUS))
        assertNull(NotificationRules.alertFor(old, new, NotifyLevel.KEY))
    }

    @Test
    fun keyMomentsAndProblemsAlwaysCount() {
        val old = d(DeliveryStatus.IN_TRANSIT)
        assertEquals(
            AlertKind.KEY,
            NotificationRules.alertFor(old, d(DeliveryStatus.OUT_FOR_DELIVERY), NotifyLevel.KEY)?.kind,
        )
        assertEquals(
            AlertKind.PROBLEM,
            NotificationRules.alertFor(old, d(DeliveryStatus.FAILED_ATTEMPT), NotifyLevel.KEY)?.kind,
        )
    }

    @Test
    fun shippedIsAStatusChangeButNotAKeyMoment() {
        val old = d(DeliveryStatus.INFO_RECEIVED)
        val new = d(DeliveryStatus.IN_TRANSIT, "Shipped")
        assertEquals(AlertKind.MINOR, NotificationRules.alertFor(old, new, NotifyLevel.STATUS)?.kind)
        assertNull(NotificationRules.alertFor(old, new, NotifyLevel.KEY))
    }

    @Test
    fun mutedAndNewDeliveriesAreSkipped() {
        val previous = listOf(d(DeliveryStatus.IN_TRANSIT, id = "1"), d(DeliveryStatus.IN_TRANSIT, id = "2"))
        val current = listOf(
            d(DeliveryStatus.DELIVERED, id = "1"),
            d(DeliveryStatus.DELIVERED, id = "2"),
            d(DeliveryStatus.DELIVERED, id = "3"), // just added
        )
        val alerts = NotificationRules.alerts(previous, current, NotifyLevel.KEY, muted = setOf("rm|2"))
        assertEquals(listOf("rm|1"), alerts.map { it.delivery.id })
    }

    @Test
    fun quietHoursAcrossMidnight() {
        val s = NotificationSettings(quietHours = true, quietStart = 22 * 60, quietEnd = 7 * 60)
        assertTrue(NotificationRules.inQuietHours(LocalTime.of(23, 30), s))
        assertTrue(NotificationRules.inQuietHours(LocalTime.of(6, 59), s))
        assertFalse(NotificationRules.inQuietHours(LocalTime.of(7, 0), s))
        assertFalse(NotificationRules.inQuietHours(LocalTime.of(23, 30), s.copy(quietHours = false)))
    }

    @Test
    fun shortTimesForSmallSpaces() {
        val windowed = d(DeliveryStatus.OUT_FOR_DELIVERY, expected = "2026-11-10 14:00:00", expectedEnd = "2026-11-10 16:00:00")
        assertEquals("2–4pm", NotificationRules.timeWindowToday(windowed, today, is24Hour = false))
        assertEquals("14:00–16:00", NotificationRules.timeWindowToday(windowed, today, is24Hour = true))
        assertEquals("Out for delivery · 2–4pm", NotificationRules.headline(windowed, today, is24Hour = false))
        assertEquals("2–4pm", NotificationRules.chipText(windowed, today, is24Hour = false))
        assertEquals("14:00", NotificationRules.chipText(windowed, today, is24Hour = true)) // window too long
    }

    @Test
    fun dateOnlyEstimates() {
        assertEquals("Today", NotificationRules.chipText(d(DeliveryStatus.OUT_FOR_DELIVERY, expected = "2026-11-10"), today, false))
        assertEquals(
            "In transit · due tomorrow",
            NotificationRules.headline(d(DeliveryStatus.IN_TRANSIT, expected = "2026-11-11"), today, false),
        )
        assertEquals("Delivered", NotificationRules.headline(d(DeliveryStatus.DELIVERED, expected = "2026-11-10"), today, false))
    }

    @Test
    fun onlyOutForDeliveryGetsALiveCard() {
        assertTrue(NotificationRules.wantsLiveUpdate(d(DeliveryStatus.OUT_FOR_DELIVERY)))
        assertFalse(NotificationRules.wantsLiveUpdate(d(DeliveryStatus.IN_TRANSIT, expected = "2026-11-10")))
    }

    private val overnight = NotificationSettings(quietHours = true, quietStart = 22 * 60, quietEnd = 7 * 60)

    @Test
    fun checksOutsideQuietHoursKeepTheirTime() {
        val t = java.time.LocalDateTime.parse("2026-11-10T21:45")
        assertEquals(t, NotificationRules.outsideQuietHours(t, overnight))
    }

    @Test
    fun checksLateInTheEveningWaitUntilMorning() {
        assertEquals(
            java.time.LocalDateTime.parse("2026-11-11T07:00"),
            NotificationRules.outsideQuietHours(java.time.LocalDateTime.parse("2026-11-10T22:15"), overnight),
        )
    }

    @Test
    fun checksAfterMidnightWaitUntilTheSameMorning() {
        assertEquals(
            java.time.LocalDateTime.parse("2026-11-11T07:00"),
            NotificationRules.outsideQuietHours(java.time.LocalDateTime.parse("2026-11-11T03:30"), overnight),
        )
    }

    @Test
    fun daytimeQuietHoursEndTheSameDay() {
        val s = NotificationSettings(quietHours = true, quietStart = 13 * 60, quietEnd = 14 * 60 + 30)
        assertEquals(
            java.time.LocalDateTime.parse("2026-11-10T14:30"),
            NotificationRules.outsideQuietHours(java.time.LocalDateTime.parse("2026-11-10T13:05"), s),
        )
    }

    @Test
    fun quietHoursOffNeverMoveChecks() {
        val t = java.time.LocalDateTime.parse("2026-11-11T03:30")
        assertEquals(t, NotificationRules.outsideQuietHours(t, overnight.copy(quietHours = false)))
    }
}
