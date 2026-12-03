package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalTime

class TimeInTextTest {

    private val thursday = DayOfWeek.THURSDAY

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
        findsNothing("Your parcel is between 2 and 4 stops away")
        findsNothing("Between 16:00 and 11:00") // backwards
        findsNothing("Between 01:00 and 02:00") // the middle of the night
    }
}
