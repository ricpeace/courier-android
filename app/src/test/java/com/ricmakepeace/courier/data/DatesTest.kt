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
