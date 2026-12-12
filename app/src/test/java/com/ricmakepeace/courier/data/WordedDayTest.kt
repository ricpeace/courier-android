package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WordedDayTest {
    private val fri = LocalDate.of(2026, 12, 11)
    private val sat = LocalDate.of(2026, 12, 12)

    // Royal Mail's words on Ric's parcel, 11 Dec 2026. Parcel gave no expected date, and the update none of its own.
    private val royalMail = "As requested, we'll arrange a Redelivery for your item on Sat 12 Dec. You need to be 18 or " +
        "over to take delivery of your item. Please have your valid passport or driving licence ready."
    private val missed = "Sorry, we tried to deliver your parcel on Fri 11 Dec. To book a redelivery, please choose an option below."

    private fun d(vararg events: Pair<String, String>, status: DeliveryStatus = DeliveryStatus.IN_TRANSIT, expected: String? = null, name: String = "Coffee") =
        Delivery(
            carrierCode = "rm", description = name, status = status, trackingNumber = name,
            events = events.map { (text, date) -> DeliveryEvent(text, date, null, null) },
            extraInformation = null, dateExpected = expected, dateExpectedEnd = null, timestampExpected = null, timestampExpectedEnd = null,
        )

    @Test
    fun aBookedRedeliveryShowsItsDay() {
        val coffee = d(royalMail to "")
        assertEquals(1L, Dates.daysUntil(coffee, fri))
        assertEquals("Expected tomorrow", Dates.expectedText(coffee, fri))
        assertEquals("Tomorrow", Dates.shortWhen(coffee, fri)?.short)
        assertEquals("due tomorrow", NotificationRules.expectedShort(coffee, fri, is24Hour = true))
        // The day itself.
        assertEquals(0L, Dates.daysUntil(coffee, sat))
        assertEquals("Expected today", Dates.expectedText(coffee, sat))
        assertEquals(listOf(coffee), MorningSummary.dueToday(listOf(coffee), emptySet(), sat))
        assertTrue(RefreshPlanner.needsCloseWatch(coffee, sat.atTime(10, 0)))
    }

    @Test
    fun itSortsByThatDay() {
        val undated = d("In transit" to "2026-12-10 09:00", name = "undated")
        val monday = d("In transit" to "2026-12-10 09:00", expected = "2026-12-14", name = "monday")
        val coffee = d(royalMail to "", name = "coffee")
        assertEquals(listOf("coffee", "monday", "undated"), Digest.activeInOrder(listOf(undated, monday, coffee), fri).map { it.description })
    }

    @Test
    fun itReplacesTheMissedDateButNotALaterOne() {
        assertEquals(sat, d(royalMail to "", expected = "2026-12-11 09:00").expected(fri)?.day)
        assertEquals(LocalDate.of(2026, 12, 14), d(royalMail to "", expected = "2026-12-14").expected(fri)?.day)
        // The same day: Parcel's has a time.
        assertEquals(true, d(royalMail to "", expected = "2026-12-12 10:30").expected(fri)?.start?.hasTime)
    }

    @Test
    fun laterScansKeepItUntilItsMissedAgain() {
        val booked = royalMail to "2026-12-11 17:00"
        val depot = "Item received at Docklands DO" to "2026-12-11 19:00"
        assertEquals(sat, WordedDay.day(d(depot, booked, missed to "2026-12-11 11:42"), fri))
        assertNull(WordedDay.day(d(missed to "2026-12-12 11:00", booked), sat))
        assertNull(WordedDay.day(d(depot, missed to "2026-12-12 11:00", booked), sat))
        for (status in listOf(DeliveryStatus.DELIVERED, DeliveryStatus.READY_FOR_PICKUP, DeliveryStatus.EXCEPTION)) {
            assertNull(status.name, WordedDay.day(d(booked, status = status), fri))
        }
        // Out for delivery is today, whatever was booked before; but a newer booking for tomorrow isn't.
        assertEquals(0L, Dates.daysUntil(d(depot, booked, status = DeliveryStatus.OUT_FOR_DELIVERY), sat.plusDays(2)))
        assertEquals(1L, Dates.daysUntil(d(booked, status = DeliveryStatus.OUT_FOR_DELIVERY), fri))
    }

    @Test
    fun otherWaysOfSayingIt() {
        fun day(text: String, written: LocalDate? = fri) = WordedDay.dayIn(text, written, fri)
        val mon = LocalDate.of(2026, 12, 14)
        assertEquals(mon, day("Your redelivery has been scheduled for 14th December"))
        assertEquals(mon, day("Redelivery booked: Dec 14"))
        assertEquals(mon, day("Redelivery booked for 14 Dec 10:00 - 14:00"))
        assertEquals(mon, day("Redelivery booked for Monday"))
        assertEquals(sat, day("Your parcel will be redelivered tomorrow"))
        assertEquals(sat, day("We tried to deliver on Fri 11 Dec. We'll try again on Sat 12 Dec."))
        assertEquals(sat, day("As requested on Fri 11 Dec, we'll redeliver on Sat 12 Dec"))
        assertEquals(LocalDate.of(2027, 1, 2), day("Redelivery booked for 2 Jan"))
        // No day to go by, or not a delivery's.
        assertNull(day("Your parcel will be redelivered tomorrow", written = null))
        assertNull(day("Redelivery requested"))
        assertNull(day("As requested, we're holding your item for delivery until Sat 19 Dec"))
        assertNull(day("As requested, we'll keep your item. Delivery ends on Sat 19 Dec"))
        assertNull(day("Your item is due for delivery on Sat 12 Dec"))
    }

    @Test
    fun dueForDeliveryTodayIsToday() {
        // What replaced the booking on Ric's parcel on the morning of 12 Dec 2026.
        val royalMail = "Item received Docklands DO, due delivery today, Your Item was received by Docklands DO on Sat 12 Dec " +
            "and is now due for delivery today. You need to be 18 or over to take delivery or collect your parcel."
        for (date in listOf("", "2026-12-12 07:40:00")) {
            assertEquals(date, 0L, Dates.daysUntil(d(royalMail to date), sat))
            assertEquals(date, "Expected today", Dates.expectedText(d(royalMail to date), sat))
            // Yesterday's "today" isn't today's.
            assertNull(date, Dates.daysUntil(d(royalMail to date), sat.plusDays(1)))
        }
        assertEquals(sat, d(royalMail to "", expected = "2026-12-11").expected(sat)?.day)
        for (text in listOf("Your parcel will be delivered today", "We'll deliver your parcel today", "Arriving later today")) {
            assertEquals(text, sat, WordedDay.day(d(text to "2026-12-12 08:00"), sat))
            assertNull(text, WordedDay.day(d(text to ""), sat)) // whose today?
        }
        for (text in listOf("Your parcel will not be delivered today", "It isn't due for delivery today", "Arrived at depot today", "Delivery attempted today")) {
            assertNull(text, WordedDay.day(d(text to "2026-12-12 08:00"), sat))
        }
        // Missed later the same day.
        assertNull(WordedDay.day(d(missed to "2026-12-12 13:00", royalMail to "2026-12-12 07:40"), sat))
    }

    @Test
    fun theMoveIsNewsOnceOnly() {
        val before = d(missed to "", expected = "2026-12-11")
        val booked = d(royalMail to "", expected = "2026-12-11")
        val alert = NotificationRules.alertFor(before, booked, NotifyLevel.STATUS, fri)
        assertEquals(fri, alert?.dateMovedFrom)
        assertEquals("Now expected tomorrow", NotificationRules.alertText(alert!!, fri, is24Hour = true).line)
        // Parcel catching up says nothing new, and nor does the booking dropping out of the updates.
        assertNull(NotificationRules.alertFor(booked, booked.copy(dateExpected = "2026-12-12"), NotifyLevel.STATUS, fri))
        assertNull(NotificationRules.alertFor(booked, d("Item at Docklands DO" to "", expected = "2026-12-11"), NotifyLevel.STATUS, fri))
    }
}
