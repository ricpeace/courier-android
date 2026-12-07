package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class MorningSummaryTest {

    private val today: LocalDate = LocalDate.parse("2026-11-10")

    private fun d(
        name: String,
        status: DeliveryStatus = DeliveryStatus.IN_TRANSIT,
        expected: String? = null,
        expectedEnd: String? = null,
        event: String = "Scan",
    ) = Delivery(
        "rm", name, status, name,
        listOf(DeliveryEvent(event, "2026-11-10 06:30:00", null, null)),
        null, expected, expectedEnd, null, null,
    )

    private fun at(s: String) = LocalDateTime.parse(s)

    private fun due(vararg ds: Delivery, muted: Set<String> = emptySet()) =
        MorningSummary.dueToday(ds.toList(), muted, today).map { it.description }

    private val off = NotificationSettings()
    private val overnight = NotificationSettings(quietHours = true, quietStart = 22 * 60, quietEnd = 6 * 60 + 30)

    // ---- Which parcels count ----

    @Test
    fun singleDateTodayCounts() {
        assertEquals(listOf("A"), due(d("A", expected = "2026-11-10")))
    }

    @Test
    fun rangeSpanningTodayCounts() {
        assertEquals(listOf("A"), due(d("A", expected = "2026-11-09", expectedEnd = "2026-11-11")))
    }

    @Test
    fun rangeThatEndedYesterdayDoesNot() {
        assertEquals(emptyList<String>(), due(d("A", expected = "2026-11-08", expectedEnd = "2026-11-09")))
        assertEquals(emptyList<String>(), due(d("B", expected = "2026-11-09")))
    }

    @Test
    fun tomorrowDoesNot() {
        assertEquals(emptyList<String>(), due(d("A", expected = "2026-11-11", expectedEnd = "2026-11-12")))
    }

    @Test
    fun outForDeliveryWithNoDateCounts() {
        assertEquals(listOf("A"), due(d("A", DeliveryStatus.OUT_FOR_DELIVERY)))
    }

    @Test
    fun deliveredAndMutedDoNot() {
        assertEquals(emptyList<String>(), due(d("A", DeliveryStatus.DELIVERED, expected = "2026-11-10")))
        assertEquals(
            listOf("B"),
            due(d("A", expected = "2026-11-10"), d("B", expected = "2026-11-10"), muted = setOf(d("A").id)),
        )
    }

    @Test
    fun noDateAndNotOutDoesNot() {
        assertEquals(emptyList<String>(), due(d("A")))
    }

    // ---- Order ----

    @Test
    fun soonestFirstThenThoseWithoutATimeInParcelsOrder() {
        val order = due(
            d("No time 1", expected = "2026-11-10"),
            d("Afternoon", expected = "2026-11-10 14:00:00", expectedEnd = "2026-11-10 16:00:00"),
            d("No time 2", DeliveryStatus.OUT_FOR_DELIVERY),
            d("Morning", DeliveryStatus.OUT_FOR_DELIVERY, event = "Your parcel will be with you today between 09:00 and 10:00"),
        )
        assertEquals(listOf("Morning", "Afternoon", "No time 1", "No time 2"), order)
    }

    // ---- Wording ----

    @Test
    fun oneParcelIsNamedWithItsWindow() {
        val nike = d("Nike trainers", DeliveryStatus.OUT_FOR_DELIVERY, event = "Your parcel will be with you today between 11:23 and 12:23")
        val text = MorningSummary.text(listOf(nike), today, is24Hour = true)!!
        assertEquals("Nike trainers", text.title)
        assertEquals("Due today · 11:23–12:23", text.line)
        assertEquals(emptyList<String>(), text.lines)
        assertEquals(nike.id, text.deliveryId)
    }

    @Test
    fun oneParcelWithoutATimeIsJustDueToday() {
        val text = MorningSummary.text(listOf(d("Amazon order", expected = "2026-11-10")), today, is24Hour = true)!!
        assertEquals("Due today", text.line)
    }

    @Test
    fun severalParcelsAreCountedAndListed() {
        val parcels = listOf(
            d("Amazon order", expected = "2026-11-10"),
            d("Nike trainers", DeliveryStatus.OUT_FOR_DELIVERY, event = "Your parcel will be with you today between 11:23 and 12:23"),
        )
        val text = MorningSummary.text(MorningSummary.dueToday(parcels, emptySet(), today), today, is24Hour = true)!!
        assertEquals("2 parcels due today", text.title)
        assertEquals("Nike trainers, Amazon order", text.line)
        assertEquals(listOf("Nike trainers · 11:23–12:23", "Amazon order"), text.lines)
        assertNull(text.deliveryId)
    }

    @Test
    fun windowFollowsTheTwelveHourClock() {
        val d = d("A", expected = "2026-11-10 14:00:00", expectedEnd = "2026-11-10 16:00:00")
        assertEquals("Due today · 2–4pm", MorningSummary.text(listOf(d), today, is24Hour = false)!!.line)
    }

    @Test
    fun nothingDueMeansNoText() {
        assertNull(MorningSummary.text(emptyList(), today, is24Hour = true))
    }

    // ---- When ----

    @Test
    fun withoutQuietHoursItsDueFromSevenUntilNoon() {
        assertEquals(LocalTime.of(7, 0), MorningSummary.time(off))
        assertFalse(MorningSummary.isDue(at("2026-11-10T06:59"), off, null))
        assertTrue(MorningSummary.isDue(at("2026-11-10T07:00"), off, null))
        assertTrue(MorningSummary.isDue(at("2026-11-10T11:59"), off, null))
        assertFalse(MorningSummary.isDue(at("2026-11-10T12:00"), off, null))
    }

    @Test
    fun withQuietHoursItsDueWhenTheyEnd() {
        assertEquals(LocalTime.of(6, 30), MorningSummary.time(overnight))
        assertFalse(MorningSummary.isDue(at("2026-11-10T06:29"), overnight, null))
        assertTrue(MorningSummary.isDue(at("2026-11-10T06:30"), overnight, null))
        assertFalse(MorningSummary.isDue(at("2026-11-10T12:00"), overnight, null))
    }

    @Test
    fun onceADay() {
        assertFalse(MorningSummary.isDue(at("2026-11-10T08:00"), off, today))
        assertTrue(MorningSummary.isDue(at("2026-11-10T08:00"), off, today.minusDays(1)))
    }

    @Test
    fun notWhenSwitchedOff() {
        assertFalse(MorningSummary.isDue(at("2026-11-10T08:00"), off.copy(morningSummary = false), null))
    }

    @Test
    fun quietHoursEndingAfterNoonStillGetOne() {
        val late = NotificationSettings(quietHours = true, quietStart = 3 * 60, quietEnd = 13 * 60)
        assertFalse(MorningSummary.isDue(at("2026-11-10T12:30"), late, null))
        assertTrue(MorningSummary.isDue(at("2026-11-10T13:00"), late, null))
        assertTrue(MorningSummary.isDue(at("2026-11-10T20:00"), late, null))
    }

    @Test
    fun settingSaysWhichTime() {
        assertEquals("One notification with the parcels due that day, at 07:00", MorningSummary.settingText(off, true))
        assertEquals("One notification with the parcels due that day, at 7am", MorningSummary.settingText(off, false))
        assertEquals(
            "One notification with the parcels due that day, when quiet hours end at 6:30am",
            MorningSummary.settingText(overnight, false),
        )
    }

    // ---- The planner keeps a check at the morning time ----

    private val daily6pm = RefreshSettings(RefreshInterval.DAILY, dailyMinuteOfDay = 18 * 60)

    private fun next(s: NotificationSettings, now: String, last: String? = now, cooldown: String? = null, refresh: RefreshSettings = daily6pm) =
        at(now).let { n ->
            RefreshPlanner.nextCheckAt(refresh, emptyList(), last?.let(::at), n, cooldown?.let(::at), MorningSummary.nextAt(n, s))
        }

    @Test
    fun dailyEveningChecksGainOneAtTheMorningTime() {
        assertEquals(at("2026-11-11T07:00"), next(off, "2026-11-10T18:00"))
        // After the morning check, the evening one is next again.
        assertEquals(at("2026-11-11T18:00"), next(off, "2026-11-11T07:00"))
    }

    @Test
    fun morningTimeFollowsQuietHours() {
        assertEquals(at("2026-11-11T06:30"), next(overnight, "2026-11-10T18:00"))
    }

    @Test
    fun noEarlierCheckWhenTheSummaryIsOff() {
        assertEquals(at("2026-11-11T18:00"), next(off.copy(morningSummary = false), "2026-11-10T18:00"))
    }

    @Test
    fun hourlyChecksAlsoLandOnTheMorningTime() {
        val hourly = RefreshSettings(RefreshInterval.HOURLY)
        assertEquals(at("2026-11-10T07:00"), next(off, "2026-11-10T06:30", refresh = hourly))
        assertEquals(at("2026-11-10T08:00"), next(off, "2026-11-10T07:00", refresh = hourly))
    }

    @Test
    fun checksDueSoonerAreLeftAlone() {
        assertEquals(at("2026-11-10T06:50"), next(off, "2026-11-10T06:20", refresh = RefreshSettings(RefreshInterval.MINUTES_30)))
    }

    @Test
    fun parcelsCooldownStillWins() {
        assertEquals(at("2026-11-11T07:10"), next(off, "2026-11-10T18:00", cooldown = "2026-11-11T07:10"))
    }

    // ---- Saved settings ----

    @get:Rule val tmp = TemporaryFolder()

    /** Never asked for anything: these tests only touch the saved settings. */
    private object NoNetwork : ParcelClient {
        override suspend fun fetchDeliveriesJson(apiKey: String): String = error("no network in tests")
        override suspend fun addDelivery(apiKey: String, d: NewDelivery) = error("no network in tests")
        override suspend fun fetchCarriersJson(): String = error("no network in tests")
    }

    @Test
    fun onByDefaultAndSavedWithTheDayItWasDone() {
        val prefs = FakeSharedPreferences()
        val repo = DeliveryRepository(prefs, tmp.newFolder(), NoNetwork)
        assertTrue(repo.notificationSettings.morningSummary)
        assertNull(repo.morningSummaryDay)

        repo.notificationSettings = repo.notificationSettings.copy(morningSummary = false)
        repo.morningSummaryDay = today
        val again = DeliveryRepository(prefs, tmp.newFolder(), NoNetwork)
        assertFalse(again.notificationSettings.morningSummary)
        assertEquals(today, again.morningSummaryDay)
    }
}
