package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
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
}
