package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KnownSitesTest {

    @Test
    fun royalMailSuperHubsBecomeTheirTowns() {
        assertEquals("Warrington, United Kingdom", KnownSites.townFor("North West Super Hub"))
        assertEquals("Warrington, United Kingdom", KnownSites.townFor("NORTH WEST SUPER HUB"))
        assertEquals("Warrington, United Kingdom", KnownSites.townFor("Royal Mail North-West Parcels Superhub"))
        assertEquals("Daventry, United Kingdom", KnownSites.townFor("Midlands Super Hub"))
    }

    @Test
    fun otherNamesAreLeftAlone() {
        assertNull(KnownSites.townFor("North West Delivery Office"))
        assertNull(KnownSites.townFor("East Midlands Airport"))
        assertNull(KnownSites.townFor("Super Hub"))
    }

    @Test
    fun usedForLocationsAndUpdateWording() {
        assertEquals("Warrington, United Kingdom", MapRoute.cleanLocationQuery("North West Super Hub"))
        assertEquals("Warrington, United Kingdom", PlaceInText.find("Your item has arrived at the North West Super Hub"))
        val events = listOf(
            DeliveryEvent("Item received", "", "North West Super Hub", null),
            DeliveryEvent("Sorted", "", "NORTH WEST SUPER HUB", null),
        )
        assertEquals(listOf("Warrington, United Kingdom"), MapRoute.locationsToLookUp(events))
    }
}
