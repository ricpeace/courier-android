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
}
