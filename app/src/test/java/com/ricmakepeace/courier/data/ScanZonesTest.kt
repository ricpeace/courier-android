package com.ricmakepeace.courier.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class ScanZonesTest {
    private lateinit var saved: Locale

    @Before fun setUp() {
        saved = Locale.getDefault()
        Locale.setDefault(Locale.UK)
    }

    @After fun tearDown() = Locale.setDefault(saved)

    private val london = ZoneId.of("Europe/London")
    private val newYork = ZoneId.of("America/New_York")
    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun scan(date: String, location: String? = null, text: String = "In transit") = DeliveryEvent(text, date, location, null)

    private fun delivery(carrier: String, vararg events: DeliveryEvent, tracking: String = "DEMO000001") = Delivery(
        carrierCode = carrier, description = "Parcel", status = DeliveryStatus.IN_TRANSIT, trackingNumber = tracking,
        events = events.toList(), extraInformation = null, dateExpected = null, dateExpectedEnd = null,
        timestampExpected = null, timestampExpectedEnd = null,
    )

    // ---- Which zone a scan is in ----

    @Test fun aSingleZoneCarriersScansAreInItsCountrysZone() {
        val out = scan("2026-11-07 07:42:00", "Bristol Delivery Office", "Out for delivery")
        val received = scan("2026-11-05 18:03:00", "Swindon Mail Centre", "Item received")
        val zones = ScanZones.of(delivery("rm", out, received, tracking = "RM123456789GB"))
        assertEquals(london, zones[out])
        assertEquals(london, zones[received])
        assertEquals(ZoneId.of("Europe/Berlin"), ScanZones.of(delivery("dp", scan("2026-11-05 18:03:00", "Leipzig"))).values.single())
    }

    @Test fun aCountryWithSeveralZonesGivesNone() {
        assertEquals(emptyMap<DeliveryEvent, ZoneId>(), ScanZones.of(delivery("usps", scan("2026-11-05 18:03:00", "Chicago, IL"))))
        assertEquals(emptyMap<DeliveryEvent, ZoneId>(), ScanZones.of(delivery("au", scan("2026-11-05 18:03:00", "Sydney"))))
        assertEquals(emptyMap<DeliveryEvent, ZoneId>(), ScanZones.of(delivery("ups", scan("2026-11-05 18:03:00", "Louisville, KY, United States"))))
        assertEquals(emptyMap<DeliveryEvent, ZoneId>(), ScanZones.of(delivery("dhl", scan("2026-11-05 18:03:00", "Madrid, Spain"))))
    }

    @Test fun aGlobalCarrierGivesNoneUnlessTheScanNamesItsCountry() {
        val bath = scan("2026-11-04 12:41:00", "Bath", "Delivered")
        val koeln = scan("2026-11-03 22:15:00", "Koeln, Germany")
        val zones = ScanZones.of(delivery("ups", bath, koeln))
        assertNull(zones[bath])
        assertEquals(ZoneId.of("Europe/Berlin"), zones[koeln])
    }

    @Test fun aBareCodeAfterOneCommaCountsOnlyWhenItCantBeAUsState() {
        assertEquals("CN", ScanZones.countryIn("SHENZHEN, CN", strict = true))
        assertEquals("GB", ScanZones.countryIn("GB", strict = true))
        assertEquals("DE", ScanZones.countryIn("Koeln, NW, DE", strict = true))
        assertNull(ScanZones.countryIn("Dover, DE", strict = true))
        assertNull(ScanZones.countryIn("Indianapolis, IN", strict = true))
        // As a hint that a parcel went abroad, though, it's enough.
        assertEquals("DE", ScanZones.countryIn("Dover, DE", strict = false))
        assertEquals("DE", ScanZones.countryIn("LEIPZIG - GERMANY", strict = true))
        assertEquals("GB", ScanZones.countryIn("Cardiff, Wales", strict = true))
        assertNull(ScanZones.countryIn("XJ-44 Sort Hub", strict = true))
    }

    @Test fun aDomesticCarriersScansAbroadAreNotGivenItsZone() {
        // A Royal Mail parcel from China: the Chinese scans are in China's time, not the UK's.
        val bristol = scan("2026-11-07 07:42:00", "Bristol Delivery Office", "Out for delivery")
        val shenzhen = scan("2026-11-01 09:58:00", "Shenzhen, China", "Item posted")
        val unnamed = scan("2026-11-01 15:00:00", "Guangzhou", "Departed")
        val zones = ScanZones.of(delivery("rm", bristol, unnamed, shenzhen))
        assertEquals(shanghai, zones[shenzhen])
        assertNull(zones[unnamed])
        assertNull(zones[bristol])
    }

    @Test fun anInternationalParcelsScansInTheCarriersCountryStillCountWhenTheyNameIt() {
        val hinckley = scan("2026-11-07 23:10:00", "Hinckley, United Kingdom")
        val paris = scan("2026-11-06 18:00:00", "Paris, France")
        val zones = ScanZones.of(delivery("dpduk", hinckley, paris))
        assertEquals(london, zones[hinckley])
        assertEquals(ZoneId.of("Europe/Paris"), zones[paris])
    }

    @Test fun otherHintsOfABorderStopTheCarriersZoneToo() {
        fun zoneOf(event: DeliveryEvent, tracking: String = "DEMO000001") = ScanZones.of(delivery("rm", event, tracking = tracking))[event]
        val guangzhou = scan("2026-11-01 15:00:00", "Guangzhou", "Departed")
        // A UPU number from China Post.
        assertNull(zoneOf(guangzhou, tracking = "RR123456789CN"))
        assertEquals(london, zoneOf(guangzhou, tracking = "RR123456789GB"))
        assertNull(zoneOf(scan("2026-11-01 15:00:00", null, "Held by import customs")))
        assertNull(zoneOf(scan("2026-11-01 15:00:00", null, "Departed from the country of origin")))
        assertNull(zoneOf(scan("2026-11-01 15:00:00", null, "Your item has arrived in the UK")))
        assertNull(zoneOf(scan("2026-11-01 15:00:00", null, "Departed facility in Leipzig, Germany")))
        assertNull(zoneOf(scan("2026-11-01 15:00:00", "Heathrow Worldwide Distribution Centre")))
        // A country-like name that isn't about where the parcel is changes nothing.
        assertEquals(london, zoneOf(scan("2026-11-01 15:00:00", "Bath", "Signed for by JORDAN")))
    }

    @Test fun hermesIsLeftOutAsItCouldBeGermanyOrTheUk() {
        assertEquals(emptyMap<DeliveryEvent, ZoneId>(), ScanZones.of(delivery("hermes", scan("2026-11-09 21:40:00", "XJ-44 Sort Hub"))))
    }

    @Test fun aDateWithItsOwnOffsetIsAlreadyInThePhonesTime() {
        assertEquals(emptyMap<DeliveryEvent, ZoneId>(), ScanZones.of(delivery("rm", scan("2026-11-07T07:42:00+00:00", "Bristol"))))
    }

    // ---- When the label is shown ----

    @Test fun noLabelWhenThePhoneKeepsTheSameClock() {
        assertNull(ScanZones.label(LocalDateTime.of(2026, 1, 12, 9, 58), london, london, Locale.UK))
        assertNull(ScanZones.label(LocalDateTime.of(2026, 7, 12, 9, 58), london, london, Locale.UK))
        // Lisbon keeps the UK's clock all year.
        assertNull(ScanZones.label(LocalDateTime.of(2026, 7, 12, 9, 58), london, ZoneId.of("Europe/Lisbon"), Locale.UK))
        assertNull(ScanZones.label(LocalDateTime.of(2026, 1, 12, 9, 58), null, newYork, Locale.UK))
    }

    @Test fun aUkScanSeenFromNewYorkReadsGmtInWinterAndBstInSummer() {
        assertEquals("GMT", ScanZones.label(LocalDateTime.of(2026, 1, 12, 9, 58), london, newYork, Locale.UK))
        assertEquals("BST", ScanZones.label(LocalDateTime.of(2026, 7, 12, 9, 58), london, newYork, Locale.UK))
        assertEquals("British Summer Time", ScanZones.label(LocalDateTime.of(2026, 7, 12, 9, 58), london, newYork, Locale.UK, long = true))
    }

    @Test fun theLabelFollowsDaylightSavingOnTheScansDate() {
        // Iceland keeps GMT all year: the same as the UK in winter, an hour behind in summer.
        val reykjavik = ZoneId.of("Atlantic/Reykjavik")
        assertNull(ScanZones.label(LocalDateTime.of(2026, 3, 28, 12, 0), london, reykjavik, Locale.UK))
        assertEquals("BST", ScanZones.label(LocalDateTime.of(2026, 3, 30, 12, 0), london, reykjavik, Locale.UK))
        assertNull(ScanZones.label(LocalDateTime.of(2026, 10, 26, 12, 0), london, reykjavik, Locale.UK))
    }

    // ---- What the screens show ----

    @Test fun aHistoryRowsTimeIsLabelledOnlyWhenItHelps() {
        assertEquals("Mon 12 Jan · 09:58", Dates.eventDate("2026-01-12 09:58:00", london, london, Locale.UK))
        assertEquals("Mon 12 Jan · 09:58 GMT", Dates.eventDate("2026-01-12 09:58:00", london, newYork, Locale.UK))
        assertEquals("Sun 12 Jul · 09:58 BST", Dates.eventDate("2026-07-12 09:58:00", london, newYork, Locale.UK))
        assertEquals("Sun 1 Nov · 09:58 GMT+8", Dates.eventDate("2026-11-01 09:58:00", shanghai, london, Locale.UK))
        assertEquals("Sun 12 Jul · 09:58 British Summer Time", Dates.eventDateSpoken("2026-07-12 09:58:00", london, newYork, Locale.UK))
        // No time of day, nothing to label.
        assertEquals("Sun 12 Jul", Dates.eventDate("2026-07-12", london, newYork, Locale.UK))
        assertEquals("Mon 12 Jan · 09:58", Dates.eventDate("2026-01-12 09:58:00", null, newYork, Locale.UK))
    }

    // ---- The notification's timestamp ----

    @Test fun theNotificationTimeIsTheScansMomentInItsOwnZone() {
        val d = delivery("rm", scan("2026-07-12 09:58:00", "Bristol Delivery Office"))
        assertEquals(Instant.parse("2026-07-12T08:58:00Z"), ScanZones.latestScanInstant(d, phone = newYork))
        // Unknown zone: read as the phone's time, as before.
        val ups = delivery("ups", scan("2026-07-12 09:58:00", "Bath"))
        assertEquals(Instant.parse("2026-07-12T13:58:00Z"), ScanZones.latestScanInstant(ups, phone = newYork))
        assertNull(ScanZones.latestScanInstant(delivery("rm", scan("2026-07-12", "Bristol")), phone = newYork))
    }
}
