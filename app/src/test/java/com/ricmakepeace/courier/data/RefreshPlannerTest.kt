package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class RefreshPlannerTest {

    private fun delivery(
        status: DeliveryStatus = DeliveryStatus.IN_TRANSIT,
        expected: String? = null,
        expectedEnd: String? = null,
    ) = Delivery("rm", "Parcel", status, "1", emptyList(), null, expected, expectedEnd, null, null)

    private fun at(s: String) = LocalDateTime.parse(s)

    private val hourlySmart = RefreshSettings(RefreshInterval.HOURLY, smart = true)

    @Test
    fun outForDeliveryIsAlwaysWatched() {
        assertTrue(RefreshPlanner.needsCloseWatch(delivery(DeliveryStatus.OUT_FOR_DELIVERY), at("2026-11-10T03:00")))
    }

    @Test
    fun deliveredIsNeverWatched() {
        val d = delivery(DeliveryStatus.DELIVERED, "2026-11-10 12:00:00")
        assertFalse(RefreshPlanner.needsCloseWatch(d, at("2026-11-10T12:00")))
    }

    @Test
    fun timedEstimateWatchedFromThreeHoursBeforeUntilAnHourAfter() {
        val d = delivery(expected = "2026-11-10 14:00:00", expectedEnd = "2026-11-10 16:00:00")
        assertFalse(RefreshPlanner.needsCloseWatch(d, at("2026-11-10T10:59")))
        assertTrue(RefreshPlanner.needsCloseWatch(d, at("2026-11-10T11:00")))
        assertTrue(RefreshPlanner.needsCloseWatch(d, at("2026-11-10T17:00")))
        assertFalse(RefreshPlanner.needsCloseWatch(d, at("2026-11-10T17:01")))
    }

    @Test
    fun dateOnlyEstimateWatchedInDaytimeOnly() {
        val d = delivery(expected = "2026-11-10", expectedEnd = "2026-11-11")
        assertFalse(RefreshPlanner.needsCloseWatch(d, at("2026-11-10T04:30")))
        assertTrue(RefreshPlanner.needsCloseWatch(d, at("2026-11-10T09:00")))
        assertFalse(RefreshPlanner.needsCloseWatch(d, at("2026-11-10T23:00")))
        assertTrue(RefreshPlanner.needsCloseWatch(d, at("2026-11-11T21:00")))
        assertFalse(RefreshPlanner.needsCloseWatch(d, at("2026-11-12T09:00")))
    }

    @Test
    fun plainIntervalCountsFromLastUpdate() {
        val next = RefreshPlanner.nextCheckAt(
            RefreshSettings(RefreshInterval.HOURS_2), listOf(delivery(DeliveryStatus.OUT_FOR_DELIVERY)),
            lastChecked = at("2026-11-10T09:00"), now = at("2026-11-10T09:30"),
        )
        assertEquals(at("2026-11-10T11:00"), next) // smart is off, so out-for-delivery doesn't matter
    }

    @Test
    fun smartSwitchesToFifteenMinutesWhenSomethingIsClose() {
        val next = RefreshPlanner.nextCheckAt(
            hourlySmart, listOf(delivery(DeliveryStatus.OUT_FOR_DELIVERY)),
            lastChecked = at("2026-11-10T09:00"), now = at("2026-11-10T09:05"),
        )
        assertEquals(at("2026-11-10T09:15"), next)
    }

    @Test
    fun smartWakesUpInTimeForTheNextDueDelivery() {
        val next = RefreshPlanner.nextCheckAt(
            RefreshSettings(RefreshInterval.HOURS_4, smart = true),
            listOf(delivery(expected = "2026-11-10 14:00:00")),
            lastChecked = at("2026-11-10T09:00"), now = at("2026-11-10T09:00"),
        )
        assertEquals(at("2026-11-10T11:00"), next) // 3 hours before 14:00, not 13:00
    }

    @Test
    fun smartIsIgnoredBelowAnHour() {
        val settings = RefreshSettings(RefreshInterval.MINUTES_30, smart = true)
        assertFalse(settings.smartActive)
    }

    @Test
    fun dailyRunsAtTheChosenTime() {
        val settings = RefreshSettings(RefreshInterval.DAILY, dailyMinuteOfDay = 8 * 60 + 30)
        assertEquals(
            at("2026-11-10T08:30"),
            RefreshPlanner.nextCheckAt(settings, emptyList(), at("2026-11-10T07:00"), at("2026-11-10T07:10")),
        )
        assertEquals(
            at("2026-11-11T08:30"),
            RefreshPlanner.nextCheckAt(settings, emptyList(), at("2026-11-10T08:30"), at("2026-11-10T09:00")),
        )
    }

    @Test
    fun timeWithoutEndWatchedUntilOneHourAfter() {
        val d = delivery(expected = "2026-11-10 14:00:00")
        assertTrue(RefreshPlanner.needsCloseWatch(d, at("2026-11-10T15:00")))
        assertFalse(RefreshPlanner.needsCloseWatch(d, at("2026-11-10T15:01")))
    }

    @Test
    fun failedCheckWaitsForTheNormalGap() {
        // The last success was yesterday, but a (failed) attempt just happened: don't retry in 15 minutes.
        val next = RefreshPlanner.nextCheckAt(
            RefreshSettings(RefreshInterval.HOURS_4), emptyList(),
            lastChecked = at("2026-11-10T09:00"), now = at("2026-11-10T09:01"),
        )
        assertEquals(at("2026-11-10T13:00"), next)
    }

    @Test
    fun midnightTimestampIsTreatedAsDateOnly() {
        val midnightUtc = java.time.LocalDate.parse("2026-11-12").atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()
        val d = Delivery("rm", "Parcel", DeliveryStatus.IN_TRANSIT, "1", emptyList(), null, "2026-11-12", null, midnightUtc, null)
        assertFalse(d.expectedStart!!.hasTime)
        assertFalse(RefreshPlanner.needsCloseWatch(d, at("2026-11-11T22:30")))
        assertTrue(RefreshPlanner.needsCloseWatch(d, at("2026-11-12T10:00")))
    }

    @Test
    fun neverPlansInsideATooManyRequestsCooldown() {
        val due = listOf(delivery(DeliveryStatus.OUT_FOR_DELIVERY))
        val last = at("2026-11-10T10:00")
        val now = at("2026-11-10T10:05")
        assertEquals(at("2026-11-10T10:15"), RefreshPlanner.nextCheckAt(hourlySmart, due, last, now))
        assertEquals(at("2026-11-10T10:20"), RefreshPlanner.nextCheckAt(hourlySmart, due, last, now, notBefore = at("2026-11-10T10:20")))
        assertEquals(at("2026-11-10T10:15"), RefreshPlanner.nextCheckAt(hourlySmart, due, last, now, notBefore = at("2026-11-10T10:01")))
    }
}
