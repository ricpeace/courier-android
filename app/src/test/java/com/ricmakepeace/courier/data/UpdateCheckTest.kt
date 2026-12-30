package com.ricmakepeace.courier.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UpdateCheckTest {
    private val prefs = FakeSharedPreferences()
    private val hour = 3_600_000L
    private var now = 1_800_000_000_000L
    private var asks = 0
    private var answer: () -> String? = { "v1.2" }

    private fun check(installed: String = "1.1") = UpdateCheck(prefs, installed, { asks++; answer() }, { now })

    @Test fun versionsCompareNumberByNumber() {
        assertTrue(UpdateCheck.isNewer("1.10", "1.9"))
        assertTrue(UpdateCheck.isNewer("2.0", "1.9"))
        assertTrue(UpdateCheck.isNewer("1.1.1", "1.1"))
        for (same in listOf("1.1", "1.1.0", "1.0", "0.9", "beta", "1.2-beta", "", "1.-2")) assertFalse(same, UpdateCheck.isNewer(same, "1.1"))
    }

    @Test fun asksOnceADayAndRemembersTheAnswer() = runBlocking {
        check().checkIfDue()
        assertEquals("1.2", check().available)
        now += 23 * hour
        check().checkIfDue()
        assertEquals(1, asks)
        now += hour
        check().checkIfDue()
        assertEquals(2, asks)
    }

    @Test fun aFailedTryIsRepeatedAtTheNextOpening() = runBlocking {
        answer = { throw IOException("offline") }
        check().checkIfDue()
        assertNull(check().available)
        answer = { "v1.2" }
        check().checkIfDue()
        assertEquals("1.2", check().available)
    }

    @Test fun nothingPublishedOrAlreadyInstalledSaysNothing() = runBlocking {
        answer = { null }
        check().checkIfDue()
        assertNull(check().available)
        now += 25 * hour
        answer = { "v1.2" }
        check().checkIfDue()
        assertNull("after updating", check(installed = "1.2").available)
    }

    @Test fun notNowHoldsOnlyForThatVersion() = runBlocking {
        check().checkIfDue()
        assertEquals("1.2", check().toAnnounce)
        check().dismiss()
        assertNull(check().toAnnounce)
        assertEquals("1.2", check().available)
        now += 25 * hour
        answer = { "v1.3" }
        check().checkIfDue()
        assertEquals("1.3", check().toAnnounce)
    }
}
