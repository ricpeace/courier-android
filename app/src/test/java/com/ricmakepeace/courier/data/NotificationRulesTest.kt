package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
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
    fun aMissInTheWordingIsAProblemWhateverParcelsStatus() {
        val miss = "Sorry, we tried to deliver your parcel. To book a redelivery, please choose an option below."
        val missed = d(DeliveryStatus.IN_TRANSIT, miss)
        for (level in NotifyLevel.entries) for (before in listOf(DeliveryStatus.IN_TRANSIT, DeliveryStatus.OUT_FOR_DELIVERY)) {
            assertEquals("$before $level", AlertKind.PROBLEM, NotificationRules.alertFor(d(before), missed, level)?.kind)
        }
        assertEquals("Delivery attempt failed", NotificationRules.headline(missed, today, is24Hour = true))
        // Told once: not again when Parcel's status catches up, nor as a problem for the scans after it.
        assertNull(NotificationRules.alertFor(missed, d(DeliveryStatus.FAILED_ATTEMPT, miss), NotifyLevel.ALL))
        val depot = d(DeliveryStatus.FAILED_ATTEMPT, "Back at the depot")
        assertEquals(AlertKind.MINOR, NotificationRules.alertFor(d(DeliveryStatus.FAILED_ATTEMPT, miss), depot, NotifyLevel.ALL)?.kind)
        // A booking isn't a miss, and a live card doesn't outlive one.
        assertNull(NotificationRules.alertFor(missed, d(DeliveryStatus.IN_TRANSIT, "Redelivery booked"), NotifyLevel.KEY))
        assertFalse(NotificationRules.wantsLiveUpdate(d(DeliveryStatus.OUT_FOR_DELIVERY, miss)))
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

    // --- Expected date moved ----------------------------------------------------------------

    private fun transit(expected: String?, expectedEnd: String? = null, event: String? = "Left depot") =
        d(DeliveryStatus.IN_TRANSIT, event, expected, expectedEnd)

    private fun text(alert: Alert?) = NotificationRules.alertText(alert!!, today, is24Hour = true)

    @Test
    fun aLaterDayIsAMinorAlertThatSaysSo() {
        val alert = NotificationRules.alertFor(transit("2026-11-12"), transit("2026-11-14"), NotifyLevel.STATUS)
        assertEquals(AlertKind.MINOR, alert?.kind)
        assertEquals(LocalDate.parse("2026-11-12"), alert?.dateMovedFrom)
        assertEquals("Now expected Sat 14 Nov", text(alert).line)
        assertEquals("Now expected Sat 14 Nov\nWas Thu 12 Nov\nLeft depot", text(alert).expanded)
    }

    @Test
    fun anEarlierDayCountsToo() {
        val alert = NotificationRules.alertFor(transit("2026-11-14"), transit("2026-11-11"), NotifyLevel.STATUS)
        assertEquals(AlertKind.MINOR, alert?.kind)
        assertEquals("Now expected tomorrow", text(alert).line)
        assertEquals("Now expected tomorrow\nWas Sat 14 Nov\nLeft depot", text(alert).expanded)
    }

    @Test
    fun aMovedDateWithATimeGivesTheTimeOnceWhenExpanded() {
        val old = transit("2026-11-12 14:00:00", "2026-11-12 16:00:00")
        val new = transit("2026-11-14 09:00:00", "2026-11-14 11:00:00", event = null)
        val words = text(NotificationRules.alertFor(old, new, NotifyLevel.ALL))
        assertEquals("Now expected Sat 14 Nov", words.line)
        val lines = words.expanded.lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("Now expected Sat 14 Nov, "))
        assertEquals("Was Thu 12 Nov", lines[1])
    }

    @Test
    fun aNewWindowOnTheSameDayIsNotAnAlert() {
        val old = transit("2026-11-12 14:00:00", "2026-11-12 16:00:00")
        val new = transit("2026-11-12 09:00:00", "2026-11-12 11:00:00")
        assertNull(NotificationRules.alertFor(old, new, NotifyLevel.ALL))
        // Nor a time arriving for a day already known.
        assertNull(NotificationRules.alertFor(transit("2026-11-12"), new, NotifyLevel.ALL))
    }

    @Test
    fun aDateAppearingOrGoingIsNotAnAlert() {
        assertNull(NotificationRules.alertFor(transit(null), transit("2026-11-12"), NotifyLevel.ALL))
        assertNull(NotificationRules.alertFor(transit("2026-11-12"), transit(null), NotifyLevel.ALL))
        assertNull(NotificationRules.alertFor(transit("soon"), transit("2026-11-12"), NotifyLevel.ALL)) // unreadable before
    }

    @Test
    fun aDeliveredParcelsDateMovingIsNotAnAlert() {
        val old = d(DeliveryStatus.DELIVERED, expected = "2026-11-09")
        val new = d(DeliveryStatus.DELIVERED, expected = "2026-11-10")
        assertNull(NotificationRules.alertFor(old, new, NotifyLevel.ALL))
    }

    @Test
    fun aMovedDateIsNotAKeyMoment() {
        val old = transit("2026-11-12")
        val new = transit("2026-11-14")
        assertEquals(AlertKind.MINOR, NotificationRules.alertFor(old, new, NotifyLevel.ALL)?.kind)
        assertEquals(AlertKind.MINOR, NotificationRules.alertFor(old, new, NotifyLevel.STATUS)?.kind)
        assertNull(NotificationRules.alertFor(old, new, NotifyLevel.KEY))
    }

    @Test
    fun aMutedDeliverysDateMovingStaysSilent() {
        val previous = listOf(transit("2026-11-12"), d(DeliveryStatus.IN_TRANSIT, expected = "2026-11-12", id = "2"))
        val current = listOf(transit("2026-11-14"), d(DeliveryStatus.IN_TRANSIT, expected = "2026-11-14", id = "2"))
        val alerts = NotificationRules.alerts(previous, current, NotifyLevel.STATUS, muted = setOf("rm|2"))
        assertEquals(listOf("rm|1"), alerts.map { it.delivery.id })
    }

    @Test
    fun aStatusChangeWinsOverTheMovedDate() {
        val old = transit("2026-11-12")
        val failed = d(DeliveryStatus.FAILED_ATTEMPT, "Nobody in", expected = "2026-11-11")
        for (level in NotifyLevel.entries) {
            val alert = NotificationRules.alertFor(old, failed, level)
            assertEquals(AlertKind.PROBLEM, alert?.kind)
            assertNull(alert?.dateMovedFrom)
            assertEquals("Delivery attempt failed · due tomorrow", text(alert).line)
            assertEquals("Delivery attempt failed · due tomorrow\nNobody in\nExpected tomorrow", text(alert).expanded)
        }
    }

    @Test
    fun aNewScanWinsOverTheMovedDateWhenScansAreWanted() {
        val old = transit("2026-11-12")
        val new = transit("2026-11-14", event = "Delayed")
        val all = NotificationRules.alertFor(old, new, NotifyLevel.ALL)
        assertNull(all?.dateMovedFrom)
        assertEquals("In transit · due Sat 14 Nov", text(all).line)
        // "Status changes" doesn't want the scan, but the date it came with is still news.
        val status = NotificationRules.alertFor(old, new, NotifyLevel.STATUS)
        assertEquals(LocalDate.parse("2026-11-12"), status?.dateMovedFrom)
        assertEquals("Now expected Sat 14 Nov\nWas Thu 12 Nov\nDelayed", text(status).expanded)
        assertNull(NotificationRules.alertFor(old, new, NotifyLevel.KEY))
    }

    @Test
    fun theLiveCardCoversMinorAlertsButNotAMovedDate() {
        val out = d(DeliveryStatus.OUT_FOR_DELIVERY, expected = "2026-11-11")
        assertTrue(NotificationRules.liveCardCovers(Alert(out, AlertKind.MINOR)))
        assertFalse(NotificationRules.liveCardCovers(Alert(out, AlertKind.MINOR, dateMovedFrom = today)))
        assertFalse(NotificationRules.liveCardCovers(Alert(out, AlertKind.KEY)))
        // Out for delivery, then put back a day with no new scan.
        val alert = NotificationRules.alertFor(d(DeliveryStatus.OUT_FOR_DELIVERY, expected = "2026-11-10"), out, NotifyLevel.STATUS)
        assertEquals("Now expected tomorrow\nWas today\nScan", text(alert).expanded)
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
        assertEquals("2–4pm", NotificationRules.chipText(NotificationRules.timeToday(windowed, today), is24Hour = false))
        assertEquals("14:00", NotificationRules.chipText(NotificationRules.timeToday(windowed, today), is24Hour = true)) // window too long
    }

    @Test
    fun dateOnlyEstimates() {
        assertEquals("Today", NotificationRules.chipText(NotificationRules.timeToday(d(DeliveryStatus.OUT_FOR_DELIVERY, expected = "2026-11-10"), today), false))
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
    // --- Live card bar ------------------------------------------------------------------------

    private fun at(time: String) = LocalDateTime.parse("2026-11-10T$time")

    @Test
    fun liveBarCreepsFromTheFirstScanTowardsTheEndOfTheWindow() {
        // First scan 08:00, window 11:00-12:00: the round's third of the bar spans 08:00-12:00.
        val d = d(DeliveryStatus.OUT_FOR_DELIVERY, expected = "2026-11-10 11:00:00", expectedEnd = "2026-11-10 12:00:00")
        assertEquals(200, NotificationRules.liveBar(d, at("08:00")).progress)
        assertEquals(250, NotificationRules.liveBar(d, at("10:00")).progress)
        assertEquals(275, NotificationRules.liveBar(d, at("11:00")).windowOpens)
        assertEquals(288, NotificationRules.liveBar(d, at("11:30")).progress)
        // Late: it waits just short of the end, which only "delivered" fills.
        assertEquals(294, NotificationRules.liveBar(d, at("12:00")).progress)
        assertEquals(294, NotificationRules.liveBar(d, at("15:00")).progress)
    }

    @Test
    fun liveBarWithOneTimeHasNoWindowDot() {
        val d = d(DeliveryStatus.OUT_FOR_DELIVERY, expected = "2026-11-10 10:00:00")
        val bar = NotificationRules.liveBar(d, at("09:00"))
        assertNull(bar.windowOpens)
        assertEquals(250, bar.progress) // 08:00 to 10:00, halfway
    }

    @Test
    fun liveBarWithoutAScanTodayStartsThreeHoursBefore() {
        val d = d(DeliveryStatus.OUT_FOR_DELIVERY, event = null, expected = "2026-11-10 14:00:00")
        assertEquals(200, NotificationRules.liveBar(d, at("09:00")).progress) // before 11:00: the start of the round
        assertEquals(250, NotificationRules.liveBar(d, at("12:30")).progress)
    }

    @Test
    fun liveBarWithoutATimeTodayStaysPut() {
        val usual = NotificationRules.LiveBar(NotificationRules.journeyProgress(DeliveryStatus.OUT_FOR_DELIVERY), null)
        assertEquals(usual, NotificationRules.liveBar(d(DeliveryStatus.OUT_FOR_DELIVERY), at("10:00")))
        assertEquals(usual, NotificationRules.liveBar(d(DeliveryStatus.OUT_FOR_DELIVERY, expected = "2026-11-10"), at("10:00")))
        assertEquals(usual, NotificationRules.liveBar(d(DeliveryStatus.OUT_FOR_DELIVERY, expected = "2026-11-11 10:00:00"), at("10:00")))
        // Only out for delivery moves.
        val transit = d(DeliveryStatus.IN_TRANSIT, expected = "2026-11-10 11:00:00")
        assertEquals(NotificationRules.journeyProgress(DeliveryStatus.IN_TRANSIT), NotificationRules.liveBar(transit, at("10:00")).progress)
    }

    @Test
    fun liveBarKeepsHalfAnHourWhenTheScanComesLate() {
        // Out for delivery scanned at 11:50 for a 12:00 time: the bar spans 11:30-12:00, not 10 minutes.
        val d = Delivery(
            "rm", "Shoes", DeliveryStatus.OUT_FOR_DELIVERY, "1",
            listOf(DeliveryEvent("Out for delivery", "2026-11-10 11:50:00", null, null)),
            null, "2026-11-10 12:00:00", null, null, null,
        )
        assertEquals(267, NotificationRules.liveBar(d, at("11:50")).progress)
    }
    @Test
    fun theAppShowsAWindowFromAnEarlierUpdateToday() {
        // Ric's Google parcel: the live card had 13:20-14:20 from the morning's update, the app showed nothing.
        fun tags(vararg events: DeliveryEvent) =
            Delivery("dpduk", "Google tags", DeliveryStatus.OUT_FOR_DELIVERY, "1", events.toList(), null, null, null, null, null)
        val depot = DeliveryEvent("Your parcel has arrived at our depot", "2026-11-10 08:10:00", null, null)
        val window = DeliveryEvent("We'll deliver your parcel today between 13:20 and 14:20", "2026-11-10 06:30:00", null, null)
        val shown = Dates.expectedText(tags(depot, window), today)
        assertTrue(shown, shown!!.startsWith("Expected today, ") && " – " in shown)
        assertEquals("the same as when Parcel itself gives those times",
            Dates.expectedText(d(DeliveryStatus.OUT_FOR_DELIVERY, expected = "2026-11-10 13:20:00", expectedEnd = "2026-11-10 14:20:00"), today), shown)
        assertNull(Dates.expectedText(tags(depot), today))
        // And it sorts with today's parcels, not at the end with the undated ones.
        assertEquals(0L, Dates.daysUntil(tags(depot, window), today))
        assertEquals(0L, Dates.daysUntil(tags(depot), today)) // out for delivery is enough
        assertEquals("Today", Dates.shortWhen(tags(depot), today)?.short)
        assertNull(Dates.daysUntil(tags(depot).copy(status = DeliveryStatus.IN_TRANSIT), today))
    }

    @Test
    fun aWindowInTodaysUpdateCountsWhenParcelHasNoTime() {
        val nike = Delivery(
            "dpduk", "Nike running shoes", DeliveryStatus.OUT_FOR_DELIVERY, "1",
            listOf(
                DeliveryEvent("Your parcel will be with you today between 11:23 and 12:23", "2026-11-10 07:40:00", null, null),
                DeliveryEvent("Your parcel is at our Hinckley hub", "2026-11-09 22:10:00", null, null),
            ),
            null, "2026-11-10", null, null, null,
        )
        assertEquals("11:23", NotificationRules.chipText(NotificationRules.timeToday(nike, today), is24Hour = true))
        assertEquals("11:23am", NotificationRules.chipText(NotificationRules.timeToday(nike, today), is24Hour = false))
        assertEquals("Out for delivery · 11:23–12:23", NotificationRules.headline(nike, today, is24Hour = true))
        val time = NotificationRules.timeToday(nike, today)
        assertTrue(time!!.inLatestUpdate)
        // The bar moves too: 07:40 (first scan today) to 12:23.
        assertEquals(279, NotificationRules.liveBar(nike, at("11:23")).windowOpens)
        // Yesterday's update about a window isn't today's.
        assertEquals("Today", NotificationRules.chipText(NotificationRules.timeToday(nike, today.plusDays(1)), is24Hour = true))
    }

    @Test
    fun parcelsOwnTimeWinsOverTheWording() {
        val d = Delivery(
            "dpduk", "Shoes", DeliveryStatus.OUT_FOR_DELIVERY, "1",
            listOf(DeliveryEvent("Due between 11:23 and 12:23", "2026-11-10 07:40:00", null, null)),
            null, "2026-11-10 14:00:00", "2026-11-10 15:00:00", null, null,
        )
        assertEquals("14:00", NotificationRules.chipText(NotificationRules.timeToday(d, today), is24Hour = true))
        assertFalse(NotificationRules.timeToday(d, today)!!.inLatestUpdate)
    }

    private fun dpd(status: DeliveryStatus, expected: String?, vararg events: Pair<String, String>) = Delivery(
        "dpduk", "Shoes", status, "1",
        events.map { (text, date) -> DeliveryEvent(text, date, null, null) },
        null, expected, null, null, null,
    )

    @Test
    fun parcelsOwnTimeShowsEvenWithNoUpdates() {
        val d = dpd(DeliveryStatus.OUT_FOR_DELIVERY, "2026-11-10 14:00:00")
        assertFalse(NotificationRules.timeToday(d, today)!!.inLatestUpdate)
        assertEquals("14:00", NotificationRules.chipText(NotificationRules.timeToday(d, today), is24Hour = true))
    }

    @Test
    fun theWindowIsInTheLatestUpdateOnlyWhenItWasReadFromIt() {
        val window = "Your parcel will be with you today between 11:23 and 12:23"
        val d = dpd(DeliveryStatus.OUT_FOR_DELIVERY, "2026-11-10", window to "2026-11-10 07:40:00")
        assertTrue(NotificationRules.timeToday(d, today)!!.inLatestUpdate)
        val later = dpd(DeliveryStatus.OUT_FOR_DELIVERY, "2026-11-10", "Your driver is Sam" to "2026-11-10 09:00:00", window to "2026-11-10 07:40:00")
        assertFalse(NotificationRules.timeToday(later, today)!!.inLatestUpdate)
        assertEquals("11:23", NotificationRules.chipText(NotificationRules.timeToday(later, today), is24Hour = true))
    }

    @Test
    fun aLaterUpdateMovingItToAnotherDayDropsTheWindow() {
        val d = dpd(
            DeliveryStatus.OUT_FOR_DELIVERY, "2026-11-10",
            "Sorry, your parcel is delayed and will now arrive tomorrow" to "2026-11-10 10:00:00",
            "Your parcel will be with you today between 11:23 and 12:23" to "2026-11-10 07:40:00",
        )
        assertNull(NotificationRules.timeToday(d, today))
        assertEquals("Today", NotificationRules.chipText(NotificationRules.timeToday(d, today), is24Hour = true))
    }

    @Test
    fun wordingOnlyCountsWhileOnItsWay() {
        val failed = dpd(
            DeliveryStatus.FAILED_ATTEMPT, "2026-11-10",
            "We were unable to deliver your parcel" to "2026-11-10 13:00:00",
            "Your parcel will be with you today between 11:23 and 12:23" to "2026-11-10 07:40:00",
        )
        assertEquals("Delivery attempt failed · due today", NotificationRules.headline(failed, today, is24Hour = true))
        val pickup = dpd(DeliveryStatus.READY_FOR_PICKUP, null, "Ready to collect at Shop, open today 09:00-17:30" to "2026-11-10 08:00:00")
        assertEquals("Ready for pickup", NotificationRules.headline(pickup, today, is24Hour = true))
    }

    @Test
    fun parcelsLaterDateWinsOverTodaysWording() {
        val d = dpd(DeliveryStatus.IN_TRANSIT, "2026-11-11", "Your delivery slot is 2-4pm" to "2026-11-10 08:00:00")
        assertNull(NotificationRules.timeToday(d, today))
        assertEquals("In transit · due tomorrow", NotificationRules.headline(d, today, is24Hour = true))
    }
}
