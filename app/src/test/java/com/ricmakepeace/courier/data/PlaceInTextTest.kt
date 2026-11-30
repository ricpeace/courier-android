package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceInTextTest {

    private fun finds(expected: String, text: String) = assertEquals(text, expected, PlaceInText.find(text))
    private fun findsNothing(text: String) = assertNull(text, PlaceInText.find(text))

    @Test
    fun placeBeforeASiteWord() {
        finds("Romford", "Package in Romford delivery center awaiting transport to final destination")
        finds("Milton Keynes", "Your parcel is at our Milton Keynes hub")
        finds("Newcastle upon Tyne", "Arrived at Newcastle upon Tyne Delivery Office")
        finds("Stoke-on-Trent", "Item left the Stoke-on-Trent sorting centre")
        finds("LANGLEY", "ARRIVED AT LANGLEY DELIVERY OFFICE")
    }

    @Test
    fun placeAfterASiteWord() {
        finds("Leipzig, Germany", "Departed from facility in Leipzig, Germany")
        finds("Milton Keynes", "Processed at sorting centre in Milton Keynes")
        finds("LEIPZIG", "DEPARTED FROM FACILITY IN LEIPZIG")
    }

    @Test
    fun placeAfterAScanVerb() {
        finds("Shenzhen", "Departed from Shenzhen")
        finds("Frankfurt, Germany", "Arrived in Frankfurt, Germany")
        finds("LANGLEY HWDC", "ARRIVED AT LANGLEY HWDC")
        finds("Romford", "Arrived at Romford on Sun 22 Nov")
    }

    @Test
    fun placeInBrackets() {
        finds("Shenzhen", "【Shenzhen】 Dispatched from sorting center")
        finds("Hong Kong", "[Hong Kong] Departed")
    }

    @Test
    fun genericWordsAndCarrierNamesAreNotPlaces() {
        findsNothing("Package arrived at an Amazon facility")
        findsNothing("Arrived at USPS Regional Facility")
        findsNothing("Arrived at delivery office")
        findsNothing("Arrived At Sort Facility")
        findsNothing("ARRIVED AT DELIVERY OFFICE")
        findsNothing("Collected from Post Office")
        findsNothing("Arrived at Royal Mail Delivery Office")
        findsNothing("Arrived at destination country")
        findsNothing("Arrived at local DPD depot")
    }

    @Test
    fun doorstepsAndOrdinaryUpdatesAreNotPlaces() {
        findsNothing("Out for delivery")
        findsNothing("Delivered, left at front door")
        findsNothing("Delivered At Front Door")
        findsNothing("DELIVERED IN OR AT MAILBOX")
        findsNothing("Item received")
        findsNothing("In transit")
        findsNothing("Delivered on Sun 22 Nov")
    }

    @Test
    fun whereItsGoingIsNotWhereItIs() {
        findsNothing("On its way to our Hinckley hub")
        findsNothing("Your parcel has left the United Kingdom and is on its way to Germany")
    }

    @Test
    fun mapUsesTheTextOnlyWhenThereIsNoLocation() {
        val events = listOf(
            DeliveryEvent("Out for delivery", "", null, null),
            DeliveryEvent("Package in Romford delivery center awaiting transport", "", null, null),
            DeliveryEvent("Arrived at Bristol hub", "", "Swindon Mail Centre", null),
        )
        assertEquals(listOf("Romford", "Swindon Mail Centre"), MapRoute.locationsToLookUp(events))

        val romford = GeoPoint(51.58, 0.18)
        val swindon = GeoPoint(51.56, -1.78)
        val stops = MapRoute.stops(events, mapOf("Romford" to listOf(romford), "Swindon Mail Centre" to listOf(swindon)))
        assertEquals(listOf("Swindon Mail Centre", "Romford"), stops.map { it.location })
        assertEquals(romford, stops.last().point)
    }

    @Test
    fun worthAskingTheAiOnlyWithAPossibleName() {
        assertTrue(PlaceInText.mightNameAPlace("Handed to our partner in Leipzig for onward delivery"))
        assertTrue(PlaceInText.mightNameAPlace("Parcel with Arnhem team"))
        assertTrue(PlaceInText.mightNameAPlace("SORTED AT GATESHEAD"))
        // The first word is capitalised anyway; carrier names, dates and site words aren't names.
        assertFalse(PlaceInText.mightNameAPlace("Out for delivery"))
        assertFalse(PlaceInText.mightNameAPlace("Package arrived at an Amazon facility"))
        assertFalse(PlaceInText.mightNameAPlace("Delivered on Sun 22 Nov"))
        assertFalse(PlaceInText.mightNameAPlace("Collected from Post Office"))
        assertFalse(PlaceInText.mightNameAPlace("Item received"))
    }

    @Test
    fun mapUsesAiPlacesOnlyWhereNothingElseKnowsThePlace() {
        val events = listOf(
            DeliveryEvent("Out for delivery", "", null, null),
            DeliveryEvent("Handed to our partner in Leipzig for onward delivery", "", null, null),
            DeliveryEvent("Package in Romford delivery center", "", null, null),
            DeliveryEvent("Parcel with Arnhem team", "", "Swindon Mail Centre", null),
        )
        // Only the Leipzig update: the others have a location, a place the rules find, or no name.
        assertEquals(listOf("Handed to our partner in Leipzig for onward delivery"), MapRoute.textsWorthAsking(events))

        val ai = mapOf(
            "Handed to our partner in Leipzig for onward delivery" to "Leipzig, Germany",
            "Parcel with Arnhem team" to "Arnhem, Netherlands", // never used: it has a location
        )
        assertEquals(listOf("Leipzig, Germany", "Romford", "Swindon Mail Centre"), MapRoute.locationsToLookUp(events, ai))
        val stops = MapRoute.stops(
            events,
            mapOf("Leipzig, Germany" to listOf(GeoPoint(51.34, 12.37)), "Romford" to listOf(GeoPoint(51.58, 0.18)), "Swindon Mail Centre" to listOf(GeoPoint(51.56, -1.78))),
            ai,
        )
        assertEquals(listOf("Swindon Mail Centre", "Romford", "Leipzig, Germany"), stops.map { it.location })
    }
}
