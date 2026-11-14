package com.ricmakepeace.courier.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ShortTextsTest {

    @get:Rule val tmp = TemporaryFolder()

    private val name = "Finish Dishwasher Cleaner, Lemon, For a Deep Clean"
    private val update = "Your parcel is at the delivery depot and we'll let you know when it's out for delivery"

    private fun file() = File(tmp.root, ShortTexts.FILE_NAME)

    @Test fun spokenTextStartsWithWhatIsShown() {
        assertEquals("Box", spokenText("Box", "Box"))
        // A short name that is the start of the full one: the full one already begins with it.
        assertEquals(name, spokenText("Finish Dishwasher Cleaner", name))
        assertEquals(name, spokenText("finish dishwasher cleaner", name))
        // Otherwise the visible words come first, then the full text.
        assertEquals("Parcel is at the delivery depot, $update", spokenText("Parcel is at the delivery depot", update))
    }

    @Test fun asksOnceAndRemembersAcrossInstances() = runBlocking {
        val asked = mutableListOf<String>()
        val answers = mapOf(name to "Finish Dishwasher Cleaner", update to "Parcel is at the delivery depot")
        val shorten: suspend (ShortKind, String) -> String? = { _, t -> asked += t; answers[t] }
        val seen = mutableListOf<Map<String, String>>()

        val first = ShortTexts(file(), shorten)
        first.fill(listOf(ShortKind.NAME to name, ShortKind.UPDATE to update)) { seen += it }
        assertEquals(answers, first.known())
        assertEquals(2, seen.size)

        val second = ShortTexts(file(), shorten) // as after the app restarts
        assertEquals(answers, second.known())
        second.fill(listOf(ShortKind.NAME to name, ShortKind.UPDATE to update)) { seen += it }
        assertEquals(listOf(name, update), asked)
    }

    @Test fun noShorterVersionIsRememberedButNoAnswerIsRetried() = runBlocking {
        var calls = 0
        var available = false
        val shorten: suspend (ShortKind, String) -> String? = { _, t -> calls++; if (available) t else null }
        val texts = ShortTexts(file(), shorten)

        texts.fill(listOf(ShortKind.NAME to name)) {} // the AI gave no answer: not kept
        available = true
        texts.fill(listOf(ShortKind.NAME to name)) {} // "no shorter version": kept, not shown
        texts.fill(listOf(ShortKind.NAME to name)) {}
        assertEquals(2, calls)
        assertTrue(texts.known().isEmpty())
    }

    @Test fun keepsAtMostTheLimitDroppingTheOldest() = runBlocking {
        var clock = 0L
        val texts = ShortTexts(file(), { _, t -> t.take(5) }, now = { clock++ })
        val many = (0..ShortTexts.MAX_ENTRIES).map { ShortKind.NAME to "Delivery number $it with a long name" }
        texts.fill(many) {}
        val known = ShortTexts(file(), { _, _ -> null }).known()
        assertEquals(ShortTexts.MAX_ENTRIES, known.size)
        assertTrue(many.first().second !in known)
        assertTrue(many.last().second in known)
    }

    @Test fun anUnreadableFileIsIgnored() = runBlocking {
        file().writeText("{ not json")
        val texts = ShortTexts(file(), { _, _ -> "Finish Dishwasher Cleaner" })
        assertTrue(texts.known().isEmpty())
        texts.fill(listOf(ShortKind.NAME to name)) {}
        assertEquals(mapOf(name to "Finish Dishwasher Cleaner"), texts.known())
    }

    @Test fun onlyLongTextsAreWanted() {
        fun delivery(description: String, latest: String?) = Delivery(
            carrierCode = "rm", description = description, status = DeliveryStatus.IN_TRANSIT, trackingNumber = "X",
            events = listOfNotNull(latest?.let { DeliveryEvent(it, "2026-11-12 09:00", null, null) }),
            extraInformation = null, dateExpected = null, dateExpectedEnd = null,
            timestampExpected = null, timestampExpectedEnd = null,
        )
        val wanted = ShortTexts.wanted(
            listOf(
                delivery(name, update),
                delivery("Headphones", "Delivered"),
                delivery(name, null), // same name again: asked once
            ),
        )
        assertEquals(listOf(ShortKind.NAME to name, ShortKind.UPDATE to update), wanted)
    }
}
