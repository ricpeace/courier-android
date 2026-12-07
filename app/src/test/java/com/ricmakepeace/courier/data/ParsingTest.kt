package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.util.TimeZone

class ParsingTest {

    private fun sample() = javaClass.getResource("/sample_deliveries.json")!!.readText()

    @Test
    fun parsesAllDeliveriesAndFields() {
        val list = parseDeliveries(sample())
        assertEquals(5, list.size)
        val shoes = list[0]
        assertEquals("Running shoes", shoes.description)
        assertEquals(DeliveryStatus.OUT_FOR_DELIVERY, shoes.status)
        assertEquals("rm|RM123456789GB", shoes.id)
        assertEquals("Out for delivery", shoes.latestEvent?.text)
        assertEquals("Signature required", shoes.events[2].additional)
        assertNull(shoes.events[0].additional)
        assertTrue(list[2].events.isEmpty())
        assertEquals(DeliveryStatus.DELIVERED, list[4].status)
    }

    @Test
    fun ordersEventsNewestFirst() {
        val json = """{"success":true,"deliveries":[{"carrier_code":"x","description":"d","status_code":2,
            "tracking_number":"1","events":[
              {"event":"old","date":"2026-01-01 10:00:00"},
              {"event":"new","date":"2026-01-03 10:00:00"},
              {"event":"mid","date":"2026-01-02 10:00:00"}]}]}"""
        assertEquals(listOf("new", "mid", "old"), parseDeliveries(json)[0].events.map { it.text })
    }

    @Test
    fun keepsOriginalOrderWhenDatesAreUnreadable() {
        val json = """{"deliveries":[{"carrier_code":"x","description":"d","status_code":2,"tracking_number":"1",
            "events":[{"event":"a","date":"yesterday"},{"event":"b","date":"2026-01-03"}]}]}"""
        assertEquals(listOf("a", "b"), parseDeliveries(json)[0].events.map { it.text })
    }

    @Test
    fun unknownStatusAndMissingDescriptionAreHandled() {
        val json = """{"deliveries":[{"carrier_code":"x","description":"","status_code":99,"tracking_number":"ABC","events":[]}]}"""
        val d = parseDeliveries(json)[0]
        assertEquals("ABC", d.description)
        assertEquals(DeliveryStatus.NOT_FOUND, d.status)
    }

    @Test
    fun parsesDateShapes() {
        assertEquals(LocalDateTime.of(2026, 11, 10, 9, 0), DateParse.parse("2026-11-10 09:00:00")!!.dateTime)
        assertTrue(DateParse.parse("2026-11-10T09:00")!!.hasTime)
        assertFalse(DateParse.parse("2026-11-10")!!.hasTime)
        assertFalse(DateParse.parse("2026-11-10 00:00:00")!!.hasTime)
        assertEquals(LocalDateTime.of(2026, 11, 10, 0, 0), DateParse.parse("10.11.2026")!!.dateTime)
        assertTrue(DateParse.parse("2026-11-10T09:00:00+01:00") != null)
        assertNull(DateParse.parse("soon"))
        assertNull(DateParse.parse(""))
    }

    @Test
    fun epochSecondsAndMillisAgree() {
        assertEquals(DateParse.fromEpoch(1_794_000_000L), DateParse.fromEpoch(1_794_000_000_000L))
    }

    /** Runs [block] with the JVM's default time zone set to [zone], then puts the old one back. */
    private fun <T> inZone(zone: String, block: () -> T): T {
        val saved = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        try {
            return block()
        } finally {
            TimeZone.setDefault(saved)
        }
    }

    private val london = "Europe/London" // +01:00 (BST) in summer, +00:00 in winter
    private val newYork = "America/New_York" // -05:00 (EST) in winter

    @Test
    fun parseConvertsOffsetsToLocalTime() {
        inZone(london) {
            // Summer: a BST time is already London time; an EST one is 6 hours behind.
            assertEquals(DateParse.Parsed(LocalDateTime.of(2026, 6, 15, 9, 0), true, ownOffset = true), DateParse.parse("2026-06-15T09:00:00+01:00"))
            assertEquals(DateParse.Parsed(LocalDateTime.of(2026, 6, 15, 15, 0), true, ownOffset = true), DateParse.parse("2026-06-15T09:00:00-05:00"))
            // Winter: 23:59:59 in New York on New Year's Eve is already next year in London.
            assertEquals(DateParse.Parsed(LocalDateTime.of(2027, 1, 1, 4, 59, 59), true, ownOffset = true), DateParse.parse("2026-12-31T23:59:59-05:00"))
            // A London midnight reached through an offset is still a time someone gave.
            assertEquals(DateParse.Parsed(LocalDateTime.of(2026, 6, 15, 0, 0), true, ownOffset = true), DateParse.parse("2026-06-14T23:00:00Z"))
        }
        inZone(newYork) {
            assertEquals(DateParse.Parsed(LocalDateTime.of(2026, 12, 31, 18, 59, 59), true, ownOffset = true), DateParse.parse("2026-12-31T23:59:59Z"))
            assertEquals(DateParse.Parsed(LocalDateTime.of(2028, 2, 28, 19, 30), true, ownOffset = true), DateParse.parse("2028-02-29T00:30:00Z"))
        }
    }

    @Test
    fun parseWithoutOffsetIgnoresTheTimeZone() {
        for (zone in listOf(london, newYork)) inZone(zone) {
            assertEquals(DateParse.Parsed(LocalDateTime.of(2026, 12, 31, 23, 59, 59), true), DateParse.parse("2026-12-31 23:59:59"))
            assertEquals(DateParse.Parsed(LocalDateTime.of(2028, 2, 29, 0, 0), false), DateParse.parse("2028-02-29"))
            assertEquals(DateParse.Parsed(LocalDateTime.of(2028, 2, 29, 0, 0), false), DateParse.parse("29.02.2028"))
        }
    }

    @Test
    fun datesThatDontExistAreUnreadable() {
        assertNull(DateParse.parse("2027-02-29")) // not a leap year
        assertNull(DateParse.parse("2026-02-31"))
        assertNull(DateParse.parse("31.04.2026 10:00"))
        assertNull(DateParse.parse("2026-13-01"))
        assertNull(DateParse.parse("2026-12-31 24:00:00"))
        assertNull(DateParse.parse("2027-02-29T10:00:00+01:00"))
    }

    @Test
    fun epochUsesLocalTimeExceptForUtcMidnight() {
        val newYearsEveUtc = 1_798_761_599L // 2026-12-31T23:59:59Z
        inZone(london) {
            assertEquals(DateParse.Parsed(LocalDateTime.of(2026, 12, 31, 23, 59, 59), true), DateParse.fromEpoch(newYearsEveUtc))
            // 08:00 UTC in June is 09:00 BST.
            assertEquals(DateParse.Parsed(LocalDateTime.of(2026, 6, 15, 9, 0), true), DateParse.fromEpoch(1_781_510_400L))
            // 23:00 UTC is London midnight in summer: a date-only estimate sent as local midnight.
            assertEquals(DateParse.Parsed(LocalDateTime.of(2026, 6, 15, 0, 0), false), DateParse.fromEpoch(1_781_478_000L))
        }
        inZone(newYork) {
            assertEquals(DateParse.Parsed(LocalDateTime.of(2026, 12, 31, 18, 59, 59), true), DateParse.fromEpoch(newYearsEveUtc))
            // 04:59:59 UTC on 1 January is still New Year's Eve in New York.
            assertEquals(DateParse.Parsed(LocalDateTime.of(2026, 12, 31, 23, 59, 59), true), DateParse.fromEpoch(1_798_779_599L))
            // UTC midnight keeps its own date in any zone, so a leap day stays 29 February.
            assertEquals(DateParse.Parsed(LocalDateTime.of(2028, 2, 29, 0, 0), false), DateParse.fromEpoch(1_835_395_200L))
            assertEquals(DateParse.fromEpoch(1_835_395_200L), DateParse.fromEpoch(1_835_395_200_000L))
        }
    }

    @Test
    fun parsesCarriers() {
        val json = """{"rm":{"name":"Royal Mail"},"apple":{"name":"Apple Store Orders","extra_required":2},
            "blp":{"name":"Belpost","name_variations":{"ru":"Белпочта"}},"allied":{"name":"Allied Express","extra_required":1}}"""
        val carriers = parseCarriers(json).associateBy { it.code }
        assertEquals(listOf("Allied Express", "Apple Store Orders", "Belpost", "Royal Mail"), parseCarriers(json).map { it.name })
        assertTrue(carriers["apple"]!!.requiresEmail)
        assertFalse(carriers["apple"]!!.showsPostcode)
        assertTrue(carriers["allied"]!!.requiresPostcode)
        assertEquals(listOf("Белпочта"), carriers["blp"]!!.otherNames)
        assertFalse(carriers["rm"]!!.showsEmail || carriers["rm"]!!.showsPostcode)
    }

    @Test
    fun oldestFirstListIsFlippedEvenWithAnUnreadableDate() {
        val json = """{"success":true,"deliveries":[{"carrier_code":"x","description":"d","status_code":2,
            "tracking_number":"1","events":[
              {"event":"first","date":"2026-01-01 10:00:00"},
              {"event":"second","date":"2026-01-02 10:00:00"},
              {"event":"latest","date":"Mon 3 Jan 14:02"}]}]}"""
        assertEquals("latest", parseDeliveries(json)[0].latestEvent?.text)
    }
}
