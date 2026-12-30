package com.ricmakepeace.courier.widget

import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryEvent
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.Digest
import com.ricmakepeace.courier.data.SavedDigest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class WidgetModelTest {

    private val zone = ZoneId.of("Europe/London")
    /** Monday 16 November 2026, 10:42. */
    private val now = LocalDateTime.of(2026, 11, 16, 10, 42)

    private lateinit var savedLocale: Locale

    @Before fun englishDates() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.UK)
    }

    @After fun restoreLocale() = Locale.setDefault(savedLocale)

    private fun millis(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()

    private fun delivery(
        name: String,
        status: DeliveryStatus = DeliveryStatus.IN_TRANSIT,
        expected: String? = null,
        expectedEnd: String? = null,
        latest: String? = "Arrived at the hub",
        eventDate: String = "2026-11-16 08:00",
    ) = Delivery(
        carrierCode = "rm", description = name, status = status, trackingNumber = name.uppercase(),
        events = listOfNotNull(latest?.let { DeliveryEvent(it, eventDate, null, null) }),
        extraInformation = null, dateExpected = expected, dateExpectedEnd = expectedEnd,
        timestampExpected = null, timestampExpectedEnd = null,
    )

    private fun input(
        deliveries: List<Delivery>,
        at: LocalDateTime = now,
        shortTexts: Map<String, String> = emptyMap(),
        digest: SavedDigest? = null,
        connected: Boolean = true,
        keyRejected: Boolean = false,
        lastUpdated: Long = millis(now.minusMinutes(0)),
    ) = WidgetInput(
        connected = connected,
        keyRejected = keyRejected,
        deliveries = deliveries,
        shortTexts = shortTexts,
        digest = digest,
        lastUpdated = lastUpdated,
        nowMillis = millis(at),
        zone = zone,
        formatTime = { it.format(DateTimeFormatter.ofPattern("HH:mm")) },
    )

    private fun build(i: WidgetInput) = WidgetModels.build(i) as WidgetModel.Connected

    private val shoes = delivery("Running shoes", DeliveryStatus.OUT_FOR_DELIVERY, "2026-11-16", latest = "Out for delivery")
    private val grinder = delivery("Coffee grinder", DeliveryStatus.READY_FOR_PICKUP, "2026-11-15", "2026-11-19", latest = "Ready to collect")
    private val books = delivery("Paperback books", expected = "2026-11-21")
    private val lamp = delivery("Desk lamp", DeliveryStatus.DELIVERED, latest = "Delivered", eventDate = "2026-11-15 14:00")
    private val undated = delivery("Mystery box", DeliveryStatus.INFO_RECEIVED, latest = "Label created")
    private val far = delivery("Sofa", expected = "2026-11-30")

    @Test fun notConnected() {
        assertEquals(WidgetModel.NotConnected, WidgetModels.build(input(listOf(shoes), connected = false)))
    }

    @Test fun rejectedKeyShowsItsOwnState() {
        assertEquals(WidgetModel.KeyRejected, WidgetModels.build(input(listOf(shoes), keyRejected = true)))
        // Without a key there's nothing to reject: the widget asks to connect.
        assertEquals(WidgetModel.NotConnected, WidgetModels.build(input(listOf(shoes), connected = false, keyRejected = true)))
    }

    @Test fun activeSoonestFirstUndatedLastDeliveredLeftOut() {
        val m = build(input(listOf(undated, books, lamp, far, grinder, shoes)))
        assertEquals(listOf("Running shoes", "Coffee grinder", "Paperback books", "Sofa", "Mystery box"), m.active.map { it.name })
        assertEquals(listOf("Today", "Until Thu", "Sat", "30 Nov", null), m.active.map { it.whenShort })
    }

    @Test fun subtitleCountsWhatsOnTheWayAndWhenItWasUpdated() {
        assertEquals("3 on the way · updated 10:42", build(input(listOf(shoes, grinder, books, lamp))).subtitle(4))
        assertEquals(
            "1 on the way · updated yesterday",
            build(input(listOf(shoes), lastUpdated = millis(now.minusDays(1)))).subtitle(4),
        )
        assertEquals("Updated 10:42", build(input(listOf(lamp))).subtitle(4))
        assertEquals("Not updated yet", build(input(emptyList(), lastUpdated = 0)).subtitle(4))
        // No digest: the "+N more" stays in the footer, not here.
        assertEquals("5 on the way · updated 10:42", build(input(listOf(shoes, grinder, books, far, undated))).subtitle(4))
    }

    @Test fun footerSaysHowManyMoreAndWhatWasDeliveredRecently() {
        val m = build(input(listOf(shoes, grinder, books, far, undated, lamp)))
        assertEquals("+1 more · 1 delivered yesterday", m.footer(shownRows = 4))
        assertEquals("1 delivered yesterday", m.footer(shownRows = 5))
        assertNull(build(input(listOf(shoes))).footer(4))
        val today = delivery("Socks", DeliveryStatus.DELIVERED, latest = "Delivered", eventDate = "2026-11-16 09:00")
        assertEquals("1 delivered today", build(input(listOf(shoes, today, lamp))).footer(4))
    }

    @Test fun shortTextsReplaceNamesAndUpdatesAndLeadWhatTalkBackReads() {
        val long = delivery(
            "Finish Dishwasher Cleaner, Lemon, For a Deep Clean",
            expected = "2026-11-17",
            latest = "Your parcel is at the delivery depot and we'll let you know when it's out for delivery",
        )
        val m = build(
            input(
                listOf(long),
                shortTexts = mapOf(
                    long.description to "Finish Dishwasher Cleaner",
                    long.latestEvent!!.text to "Parcel is at the delivery depot",
                ),
            ),
        )
        val row = m.active.single()
        assertEquals("Finish Dishwasher Cleaner", row.name)
        assertEquals("Parcel is at the delivery depot", row.update)
        assertEquals("Tomorrow", row.whenShort)
        // The short name is the start of the full one, so the full one already leads with what's
        // shown; the short update isn't, so it goes first (WCAG 2.5.3, Voice Access).
        assertEquals(
            "Finish Dishwasher Cleaner, Lemon, For a Deep Clean. In transit. Expected tomorrow. " +
                "Parcel is at the delivery depot, " +
                "Your parcel is at the delivery depot and we'll let you know when it's out for delivery",
            row.description,
        )
    }

    @Test fun noUpdateFallsBackToTheStatus() {
        val row = build(input(listOf(delivery("Box", latest = null)))).active.single()
        assertEquals("In transit", row.update)
        assertEquals("Box. In transit", row.description)
    }

    @Test fun digestShowsOnlyWhenItWasWrittenForTheseDeliveriesToday() {
        val list = listOf(shoes, grinder, books)
        val today = LocalDate.of(2026, 11, 16)
        val digest = SavedDigest(Digest.fingerprint(list, today, emptyMap()), "Shoes arrive today; grinder ready for pickup")
        val m = build(input(list, digest = digest))
        assertEquals("Shoes arrive today; grinder ready for pickup", m.digest)
        assertEquals("Shoes arrive today; grinder ready for pickup", m.footer(4))

        // A short name learnt since: the digest was written with other names, so it's not shown.
        assertNull(build(input(list, digest = digest, shortTexts = mapOf("Running shoes" to "Shoes"))).digest)
        // A delivery changed since: the stale digest is never shown, the fallback is.
        val changed = listOf(shoes.copy(status = DeliveryStatus.FAILED_ATTEMPT), grinder, books)
        assertNull(build(input(changed, digest = digest)).digest)
        // The next day "today" would be wrong.
        assertNull(build(input(list, at = now.plusDays(1), digest = digest)).digest)
        // An answer that failed the checks is kept as empty: fallback.
        val m2 = build(input(list + lamp, digest = SavedDigest(Digest.fingerprint(list + lamp, today, emptyMap()), "")))
        assertNull(m2.digest)
        assertEquals("1 delivered yesterday", m2.footer(4))
    }

    @Test fun whileTheDigestFillsTheFooterTheCountOfHiddenRowsMovesToTheSubtitle() {
        val list = listOf(shoes, grinder, books, far, undated, lamp)
        val today = LocalDate.of(2026, 11, 16)
        val m = build(input(list, digest = SavedDigest(Digest.fingerprint(list, today, emptyMap()), "Shoes arrive today")))
        assertEquals("Shoes arrive today", m.footer(4))
        assertEquals("5 on the way · +1 more · updated 10:42", m.subtitle(4))
        assertEquals("5 on the way · updated 10:42", m.subtitle(5))
    }

    @Test fun mediumMoreLabelCountsWhatDoesntFit() {
        val m = build(input(listOf(shoes, grinder, books, far, undated)))
        assertEquals(MoreLabel("+2", "2 more deliveries"), m.moreLabel(3))
        assertEquals(MoreLabel("+1", "1 more delivery"), m.moreLabel(4))
        assertNull(m.moreLabel(5))
        assertNull(m.moreLabel(6))
        assertEquals(0, build(input(listOf(lamp))).moreCount(3))
    }

    @Test fun nothingOnTheWayShowsTheLastDelivered() {
        val older = delivery("Old book", DeliveryStatus.DELIVERED, latest = "Delivered", eventDate = "2026-11-01 10:00")
        val m = build(input(listOf(older, lamp)))
        assertTrue(m.active.isEmpty())
        assertEquals("Desk lamp", m.lastDelivered?.name)
        assertEquals("Yesterday", m.lastDelivered?.whenShort)
        assertFalse(m.neverLoaded)
        assertTrue(build(input(emptyList(), lastUpdated = 0)).neverLoaded)
        assertNull(build(input(emptyList())).lastDelivered)
    }

    @Test fun relativeDaysRollOverAtMidnight() {
        val tomorrow = delivery("Shoes", expected = "2026-11-17")
        val beforeMidnight = build(input(listOf(tomorrow, lamp), at = LocalDateTime.of(2026, 11, 16, 23, 59)))
        assertEquals("Tomorrow", beforeMidnight.active.single().whenShort)
        assertEquals("Yesterday", beforeMidnight.lastDelivered?.whenShort)

        val afterMidnight = build(input(listOf(tomorrow, lamp), at = LocalDateTime.of(2026, 11, 17, 0, 1)))
        assertEquals("Today", afterMidnight.active.single().whenShort)
        assertEquals("Sun", afterMidnight.lastDelivered?.whenShort) // a past weekday is clear for a delivered one
    }

    @Test fun aMissInTheWordingShowsAsAFailedAttempt() {
        val row = build(input(listOf(delivery("Shoes", latest = "Sorry we missed you")))).active.single()
        assertEquals(DeliveryStatus.FAILED_ATTEMPT, row.status)
        assertTrue(row.description, "Delivery attempt failed" in row.description)
    }

    @Test fun shortWhenCoversRangesAndPastDates() {
        val today = LocalDate.of(2026, 11, 16)
        fun w(start: String?, end: String? = null, status: DeliveryStatus = DeliveryStatus.IN_TRANSIT) =
            Dates.shortWhen(delivery("X", status, start, end), today)?.short
        assertEquals("Today", w("2026-11-16"))
        assertEquals("Yesterday", w("2026-11-15"))
        assertEquals("12 Nov", w("2026-11-12"))
        assertEquals("Sun", w("2026-11-22"))
        assertEquals("23 Nov", w("2026-11-23"))
        assertEquals("Until today", w("2026-11-14", "2026-11-16"))
        assertEquals("Until Thu", w("2026-11-16", "2026-11-19"))
        assertEquals("Tomorrow–Thu", w("2026-11-17", "2026-11-19"))
        assertEquals("From Wed", w("2026-11-18", "2026-11-28"))
        assertEquals("14 Nov", w("2026-11-12", "2026-11-14")) // the whole range has passed
        assertNull(w(null))
        assertEquals("expected by Thursday", Dates.shortWhen(delivery("X", expected = "2026-11-16", expectedEnd = "2026-11-19"), today)?.spoken)
    }
}
