package com.ricmakepeace.courier.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

class DatesTest {
    private lateinit var saved: Locale

    @Before fun setUp() {
        saved = Locale.getDefault()
        Locale.setDefault(Locale.UK)
    }

    @After fun tearDown() = Locale.setDefault(saved)

    private val today = LocalDate.of(2026, 11, 14)
    private val nine = LocalTime.of(9, 5)

    private fun parcel(expected: String?, end: String? = null, status: DeliveryStatus = DeliveryStatus.IN_TRANSIT, update: String = "Scan") = Delivery(
        "rm", "$expected", status, "$expected-$end", listOf(DeliveryEvent(update, "2026-12-28 08:00:00", null, null)),
        null, expected, end, null, null,
    )

    @Test fun todaysComeFirstThenOverdueThenTheDaysAhead() {
        val today = LocalDate.of(2026, 12, 30)
        val all = listOf(null, "2027-01-02", "2026-12-10", "2026-12-31", "2026-12-29", "2026-12-30").map { parcel(it) }
        assertEquals(
            listOf("2026-12-30", "2026-12-29", "2026-12-10", "2026-12-31", "2027-01-02", "null"),
            Digest.activeInOrder(all, today).map { it.description },
        )
        assertEquals("Was due Thu 10 Dec", Dates.expectedText(parcel("2026-12-10"), today))
        assertEquals("Was due Tue 29 Dec", Dates.expectedText(parcel("2026-12-27", "2026-12-29"), today))
        assertEquals("was due yesterday", Dates.shortWhen(parcel("2026-12-29"), today)?.spoken)
        // It came: the day it was due says nothing.
        assertEquals(null, Dates.expectedText(parcel("2026-12-29", status = DeliveryStatus.READY_FOR_PICKUP), today))
    }

    @Test fun aMissedDeliveryComesFirstUntilItsRebooked() {
        val today = LocalDate.of(2026, 12, 30)
        fun first(update: String) = Digest.activeInOrder(listOf(parcel("2026-12-30"), parcel(null, update = update)), today).first().description
        assertEquals("null", first("Sorry we missed you"))
        assertEquals("2026-12-30", first("Redelivery booked for 2 Jan"))
    }

    @Test fun aRangeOfDaysCountsAsTodayOnEachOfThem() {
        val range = parcel("2026-12-29", "2026-12-31")
        assertEquals(listOf(1L, 0L, 0L, 0L, -1L), (28..32).map { Dates.daysUntil(range, LocalDate.of(2026, 12, 1).plusDays(it - 1L)) })
        // Definitely today comes before maybe today, whatever Parcel's order; both before an overdue one.
        val today = LocalDate.of(2026, 12, 30)
        val order = Digest.activeInOrder(listOf(parcel("2026-12-28"), range, parcel("2026-12-30")), today).map { it.description }
        assertEquals(listOf("2026-12-30", "2026-12-29", "2026-12-28"), order)
        assertEquals("Expected Tue 29 Dec – Thu 31 Dec", Dates.expectedText(range, LocalDate.of(2026, 12, 30)))
    }

    @Test fun outForDeliveryIsTodayEvenWhenLate() {
        val today = LocalDate.of(2026, 12, 30)
        val out = parcel("2026-12-29", status = DeliveryStatus.OUT_FOR_DELIVERY)
        assertEquals(0L, Dates.daysUntil(out, today))
        assertEquals("Expected today", Dates.expectedText(out, today))
        assertEquals("Today", Dates.shortWhen(out, today)?.short)
        val missed = parcel("2026-12-29", status = DeliveryStatus.OUT_FOR_DELIVERY, update = "Sorry we missed you")
        assertEquals(-1L, Dates.daysUntil(missed, today))
    }

    @Test fun comingMomentSaysTheDayOnlyWhenItIsNotToday() {
        assertEquals("09:05", Dates.comingMoment(LocalDateTime.of(today, nine), today))
        assertEquals("09:05 tomorrow", Dates.comingMoment(LocalDateTime.of(today.plusDays(1), nine), today))
        assertEquals("09:05 on Mon 16 Nov", Dates.comingMoment(LocalDateTime.of(today.plusDays(2), nine), today))
    }

    @Test fun eventDateFormatsReadableDates() {
        assertEquals("Tue 10 Nov · 07:42", Dates.eventDate("2026-11-10 07:42:00"))
        assertEquals("Tue 10 Nov", Dates.eventDate("2026-11-10"))
    }

    @Test fun eventDateDropsPlaceholdersButKeepsUnknownFormats() {
        assertEquals(null, Dates.eventDate("--//--"))
        assertEquals(null, Dates.eventDate(" -- "))
        assertEquals(null, Dates.eventDate(""))
        assertEquals("22/11/2026 14:00", Dates.eventDate(" 22/11/2026 14:00 "))
    }

    @Test fun friendlyDatesInRewritesAllNumberDates() {
        assertEquals("Your parcel was delivered on Sun 22 Nov.", Dates.friendlyDatesIn("Your parcel was delivered on 22-11-2026."))
        assertEquals("Zugestellt am Sun 22 Nov", Dates.friendlyDatesIn("Zugestellt am 22.11.2026"))
        assertEquals("Delivered Sun 22 Nov 14:05", Dates.friendlyDatesIn("Delivered 22/11/2026 14:05"))
        assertEquals("Delivered Sun 22 Nov", Dates.friendlyDatesIn("Delivered 2026-11-22"))
    }

    @Test fun friendlyDatesInReadsDayFirstUnlessOnlyMonthFirstFits() {
        assertEquals("On Sun 22 Nov", Dates.friendlyDatesIn("On 11/22/2026"))
        assertEquals("On Thu 5 Nov", Dates.friendlyDatesIn("On 05/11/2026"))
    }

    @Test fun friendlyDatesInLeavesEverythingElseAlone() {
        for (s in listOf(
            "Out for delivery",
            "Ref 31-02-2026",
            "Ref 12-05-1998",
            "Parcel 1-2-3456-7",
            "Code 22-11-20261",
            "2026-11-22T10:00",
            "Version 1.2.2026.5",
        )) assertEquals(s, Dates.friendlyDatesIn(s))
    }
}
