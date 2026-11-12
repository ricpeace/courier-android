package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarrierDetectorTest {

    private fun best(t: String) = CarrierDetector.guess(t).firstOrNull()

    @Test
    fun recognisesCommonFormats() {
        assertEquals("ups", best("1Z999AA10123456784"))
        assertEquals("rm", best("AB123456789GB"))
        assertEquals("usps", best("RA123456789US"))
        assertEquals("cems", best("EA123456789CN"))
        assertEquals("dpduk", best("15976599678709"))
        assertEquals("dhl", best("1234567890"))
        assertEquals("dhl", best("JD014600006281234567"))
        assertEquals("yodel", best("JD0002220999600001"))
        assertEquals("myher", best("H00A0A0012345678"))
        assertEquals("amzluk", best("TBA303030303030"))
        assertEquals("usps", best("9400111899223456789012"))
    }

    @Test
    fun ignoresSpacesDashesAndCase() {
        assertEquals("rm", best("ab 1234 5678 9gb"))
        assertEquals("ups", best("1z-999aa1-0123456784"))
    }

    @Test
    fun sharedFormatsOfferAlternatives() {
        assertEquals(listOf("dpduk", "fedex"), CarrierDetector.guess("159765996787096"))
    }

    @Test
    fun unknownOrShortNumbersGiveNoGuess() {
        assertEquals(emptyList<String>(), CarrierDetector.guess("ABC"))
        assertEquals(emptyList<String>(), CarrierDetector.guess("XYZ-NOT-A-NUMBER"))
    }

    @Test
    fun onlySuggestsCarriersParcelSupports() {
        val carriers = listOf(Carrier("fedex", "FedEx", emptyList(), 0))
        assertEquals(listOf("fedex"), CarrierDetector.guess("159765996787096", carriers).map { it.code })
    }

    // Finding a number in shared or copied text

    private fun extract(text: String, carriers: List<Carrier> = emptyList()) = CarrierDetector.extractFromText(text, carriers)

    @Test
    fun findsNumbersInSentences() {
        assertEquals(TrackingMatch("AB123456789GB", "rm"), extract("Your Royal Mail parcel AB123456789GB is on its way!"))
        assertEquals(
            TrackingMatch("1Z999AA10123456784", "ups"),
            extract("Track it here: https://www.ups.com/track?tracknum=1Z999AA10123456784&loc=en_GB"),
        )
        assertEquals("TBA303030303030", extract("Shipped.\nTracking ID: TBA303030303030\nThanks for shopping")?.trackingNumber)
    }

    @Test
    fun joinsNumbersSplitBySpaces() {
        assertEquals(TrackingMatch("AB123456789GB", "rm"), extract("Tracking number: AB 1234 5678 9GB"))
    }

    @Test
    fun prefersLetterFormatsOverBareDigits() {
        assertEquals("AB123456789GB", extract("Order 1234567890 shipped, tracking AB123456789GB")?.trackingNumber)
    }

    @Test
    fun prefersTheNumberAfterTrackingWords() {
        assertEquals(
            TrackingMatch("15976599678709", "dpduk"),
            extract("Order no. 123456789012. Your DPD tracking number is 15976599678709."),
        )
    }

    @Test
    fun picksTheCarrierNamedInTheText() {
        val carriers = listOf(Carrier("dpduk", "DPD UK", emptyList(), 0), Carrier("fedex", "FedEx", emptyList(), 0))
        assertEquals("fedex", extract("Your FedEx shipment 159765996787096 is on the way", carriers)?.carrierCode)
        assertEquals("dpduk", extract("Shipment 159765996787096 is on the way", carriers)?.carrierCode)
    }

    @Test
    fun splitNumberStopsWhereTheNumberEnds() {
        assertEquals(
            TrackingMatch("AB123456789GB", "rm"),
            extract("Tracking: AB 1234 5678 9GB arriving at 5pm on 14 11 2026, 2 items, ref 4471 2290 8812"),
        )
        // A digit group after the number would make a valid 15-digit one; the 14 written together wins.
        assertEquals("15976599678709", extract("Tracking 1597 6599 6787 09 1 of 2 parcels")?.trackingNumber)
        // UPS prints its numbers in six groups.
        assertEquals(
            TrackingMatch("1Z999AA10123456784", "ups"),
            extract("UPS tracking number 1Z 999 AA1 01 2345 6784 - delivery by end of day"),
        )
    }

    @Test
    fun carrierNamesMatchWholeWordsOnly() {
        assertTrue(CarrierDetector.mentions("Sent with UPS today", "UPS"))
        assertTrue(CarrierDetector.mentions("Track at https://www.ups.com/track", "UPS"))
        assertTrue(CarrierDetector.mentions("Your Royal Mail parcel", "royal mail"))
        assertFalse(CarrierDetector.mentions("Sorry if you were upset by the wait", "UPS"))
        assertFalse(CarrierDetector.mentions("Our delivery groups are busy", "UPS"))
        assertFalse(CarrierDetector.mentions("Finish the setup", "GLS"))
        assertFalse(CarrierDetector.mentions("Sent with UPS", "UP")) // too short to trust
    }

    @Test
    fun wordsContainingACarrierNameDontPickIt() {
        val carriers = listOf(
            Carrier("dpduk", "DPD UK", listOf("DPD"), 0),
            Carrier("fedex", "FedEx", emptyList(), 0),
            Carrier("ups", "UPS", emptyList(), 0),
        )
        val m = extract("Sorry if you were upset by the wait. Shipment 159765996787096 left our groups hub today", carriers)
        assertEquals(TrackingMatch("159765996787096", "dpduk"), m)
    }

    @Test
    fun loneCodeIsTakenWithoutACarrier() {
        assertEquals(TrackingMatch("XYZ12345678", null), extract("  xyz12345678 "))
        assertEquals(TrackingMatch("XYZ12345678", null), extract("XYZ-1234-5678"))
    }

    @Test
    fun noNumberNoMatch() {
        assertEquals(null, extract("See you at 5pm tomorrow"))
        assertEquals(null, extract("Call us on 555 123 4567 if anything is wrong"))
        assertEquals(null, extract(""))
    }
}
