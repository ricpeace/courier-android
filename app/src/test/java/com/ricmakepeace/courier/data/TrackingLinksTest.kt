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
        val url = TrackingLinks.url("myher", "H01ABC&x=1")!!
        assertEquals("https://www.evri.com/track/parcel/H01ABC%26x%3D1/details", url)
    }

    @Test fun spacesFromThePrintedNumberAreDropped() {
        assertEquals("https://www.royalmail.com/track-your-item#/tracking-results/VJ685496289GB", TrackingLinks.url("rm", "VJ 6854\u00A09628 9GB"))
        assertEquals("026-2044845-2997912", CarrierDetector.withoutSpaces(" 026-2044845-2997912\n"))
    }

    @Test fun unknownCarrierOrBlankNumberGivesNoLink() {
        assertNull(TrackingLinks.url("pholder", "123"))
        assertNull(TrackingLinks.url("rm", "  "))
    }

    @Test fun everyLinkIsHttpsAndCarriesTheNumber() {
        assertTrue(TrackingLinks.codes.size > 80)
        for (code in TrackingLinks.codes.filterNot { it.startsWith("amzl") }) { // Amazon retail codes have their own tests
            val url = TrackingLinks.url(code, "AB123456789GB")!!
            assertTrue(code, url.startsWith("https://"))
            assertTrue(code, "AB123456789GB" in url)
        }
    }

    @Test fun codesAreParcelsLowerCaseCodes() {
        for (code in TrackingLinks.codes) assertEquals(code, code.lowercase())
    }

    @Test fun amazonUkOrderNumberOpensThatOrder() {
        assertEquals(
            "https://www.amazon.co.uk/gp/your-account/order-details?orderID=026-1234567-7654321",
            TrackingLinks.url("amzluk", "026-1234567-7654321"),
        )
    }

    @Test fun amazonUkOtherNumbersOpenTheOrderList() {
        assertEquals("https://www.amazon.co.uk/gp/css/order-history", TrackingLinks.url("amzluk", "TBA123456789012"))
        assertEquals("https://www.amazon.co.uk/gp/css/order-history", TrackingLinks.url("amzluk", "026-123456-7654321"))
    }

    @Test fun amazonUkIgnoresSurroundingWhitespaceAndCase() {
        assertEquals(
            "https://www.amazon.co.uk/gp/your-account/order-details?orderID=026-1234567-7654321",
            TrackingLinks.url("AMZLUK", "  026-1234567-7654321\n"),
        )
        assertEquals("https://www.amazon.co.uk/gp/css/order-history", TrackingLinks.url("amzluk", " TBA123456789012 "))
        assertNull(TrackingLinks.url("amzluk", "  "))
    }

    @Test fun amazonRetailOrdersOpenTheirCountrysStore() {
        assertEquals(
            "https://www.amazon.de/gp/your-account/order-details?orderID=028-1234567-7654321",
            TrackingLinks.url("amzlde", "028-1234567-7654321"),
        )
        assertEquals("https://www.amazon.de/gp/css/order-history", TrackingLinks.url("amzlde", "TBA123456789012"))
        assertEquals(
            "https://www.amazon.co.jp/gp/your-account/order-details?orderID=503-1234567-7654321",
            TrackingLinks.url("amzljp", "503-1234567-7654321"),
        )
        assertEquals("https://www.amazon.co.jp/gp/css/order-history", TrackingLinks.url("amzljp", "TBA123456789012"))
        assertEquals("https://www.amazon.com/gp/css/order-history", TrackingLinks.url("amzlus", "TBA123456789012"))
    }

    @Test fun everyAmazonRetailCodeOpensAnAmazonHttpsPage() {
        val retail = TrackingLinks.codes.filter { it.startsWith("amzl") }
        assertEquals(22, retail.size)
        for (code in retail) {
            for (number in listOf("026-1234567-7654321", "TBA123456789012")) {
                val url = TrackingLinks.url(code, number)!!
                assertTrue(url, Regex("""https://www\.amazon\.[a-z.]+/gp/.+""").matches(url))
            }
        }
    }

    @Test fun amazonShippingUkKeepsItsOwnTracker() {
        assertEquals("https://track.amazon.co.uk/tracking/TBA123456789012", TrackingLinks.url("amshipuk", "TBA123456789012"))
        assertEquals("https://track.amazon.co.uk/tracking/026-1234567-7654321", TrackingLinks.url("amshipuk", "026-1234567-7654321"))
        assertEquals("https://track.amazon.fr/tracking/TBA123456789012", TrackingLinks.url("amshipfr", "TBA123456789012"))
        assertEquals("https://track.amazon.it/tracking/TBA123456789012", TrackingLinks.url("amshipit", "TBA123456789012"))
        assertEquals("https://www.swiship.com/track?id=TBA123456789012", TrackingLinks.url("swiship", "TBA123456789012"))
    }
}
