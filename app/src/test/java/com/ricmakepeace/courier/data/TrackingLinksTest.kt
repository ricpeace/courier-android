package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingLinksTest {

    @Test fun fillsInTheTrackingNumber() {
        assertEquals("https://track.dpd.co.uk/search?reference=15501234567890", TrackingLinks.url("dpduk", "15501234567890"))
        assertEquals("https://www.royalmail.com/track-your-item#/tracking-results/AB123456789GB", TrackingLinks.url("rm", " AB123456789GB "))
        assertEquals("https://www.ups.com/track?tracknum=1Z999AA10123456784", TrackingLinks.url("UPS", "1Z999AA10123456784"))
    }

    @Test fun encodesOddCharacters() {
        val url = TrackingLinks.url("myher", "H01 ABC&x=1")!!
        assertEquals("https://www.evri.com/track/parcel/H01%20ABC%26x%3D1/details", url)
    }

    @Test fun unknownCarrierOrBlankNumberGivesNoLink() {
        assertNull(TrackingLinks.url("pholder", "123"))
        assertNull(TrackingLinks.url("rm", "  "))
    }

    @Test fun everyLinkIsHttpsAndCarriesTheNumber() {
        assertTrue(TrackingLinks.codes.size > 80)
        for (code in TrackingLinks.codes) {
            val url = TrackingLinks.url(code, "AB123456789GB")!!
            assertTrue(code, url.startsWith("https://"))
            assertTrue(code, "AB123456789GB" in url)
        }
    }

    @Test fun codesAreParcelsLowerCaseCodes() {
        for (code in TrackingLinks.codes) assertEquals(code, code.lowercase())
    }
}
