package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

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
