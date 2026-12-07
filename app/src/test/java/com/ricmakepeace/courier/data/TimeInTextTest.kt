package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class TimeInTextTest {

    private val thursday = LocalDate.of(2026, 12, 3)

    private fun finds(start: String, end: String?, text: String) = assertEquals(
        text,
        TimeInText.Window(LocalTime.parse(start), end?.let(LocalTime::parse)),
        TimeInText.find(text, thursday),
    )

    private fun findsNothing(text: String) = assertNull(text, TimeInText.find(text, thursday))

    @Test
    fun windows() {
        finds("11:23", "12:23", "Your parcel will be with you today between 11:23 and 12:23") // DPD
        finds("14:00", "16:00", "Your item is due between 2pm and 4pm")
        finds("14:00", "16:00", "Delivery expected 2-4pm")
        finds("11:00", "13:00", "Arriving 11-1pm")
        finds("09:30", "10:30", "Driver due 9:30am – 10:30am")
        finds("10:00", "12:00", "Estimated delivery window 10:00 to 12:00")
        finds("14:30", "15:30", "We'll be with you between 2.30 p.m. and 3.30 p.m.")
    }

    @Test
    fun startOnly() {
        finds("11:25", null, "Your parcel will arrive from 11:25")
        finds("09:00", null, "Delivering after 9am")
    }

    @Test
    fun todaysOwnDayNameIsFine() {
        finds("11:23", "12:23", "Your parcel will be delivered on Thursday between 11:23 and 12:23")
    }

    @Test
    fun anotherDayIsNotToday() {
        findsNothing("Your parcel will be delivered tomorrow between 11:23 and 12:23")
        findsNothing("Your parcel will be delivered on Friday between 11:23 and 12:23")
    }

    @Test
    fun notWindows() {
        findsNothing("Out for delivery")
        findsNothing("Arriving by 10pm") // a deadline, not a window
        findsNothing("Parcel 1 of 2 left the depot")
        findsNothing("Delivered on 03.12.2026")
        findsNothing("Collected from 5 Amazon Way depot") // not 5am
        findsNothing("Your parcel can be collected from 10.12.2026") // a date, not 10:12
        findsNothing("Estimated delivery between 10.12 and 12.12")
        findsNothing("Arrived at 11:23:45 to 12:00") // part of a longer number
        findsNothing("Your parcel is between 2 and 4 stops away")
        findsNothing("Between 16:00 and 11:00") // backwards
        findsNothing("Between 01:00 and 02:00") // the middle of the night
    }

    @Test
    fun shortDayNamesAndDatesAreOtherDays() {
        findsNothing("Re-delivery booked for Weds between 9am and 12pm")
        findsNothing("Re-delivery booked for Tues between 9am and 12pm")
        findsNothing("Re-delivery booked for next week between 9am and 12pm")
        findsNothing("Re-delivery booked for 12 Dec between 9am and 12pm")
        findsNothing("Re-delivery booked for December 12th between 9am and 12pm")
        findsNothing("Re-delivery booked for 12/12 between 9am and 12pm")
        findsNothing("Re-delivery booked for 2026-12-12 between 9am and 12pm")
        // Today's own short name or date is fine.
        finds("09:00", "12:00", "Re-delivery booked for Thurs between 9am and 12pm")
        finds("09:00", "12:00", "Delivering today, 3rd December, between 9am and 12pm")
        finds("09:00", "12:00", "Delivering 03/12/2026 between 9am and 12pm")
        finds("09:00", "12:00", "Delivering 2026-12-03 between 9am and 12pm")
        findsNothing("Delivering 12/22/2026 between 9am and 12pm") // month first, when only that makes sense
        // A street isn't a month, and a time isn't a date.
        finds("09:00", "12:00", "Leaving 5 Market Street between 9am and 12pm")
        finds("14:30", null, "Driver due from 2.30pm")
    }

    @Test
    fun toMustBeAWord() {
        finds("10:00", "12:00", "Arriving 10:00 to 12:00")
        findsNothing("Arriving 10:00 tomato 12:00")
    }
}
