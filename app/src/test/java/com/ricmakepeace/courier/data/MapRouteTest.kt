package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MapRouteTest {

    private fun event(text: String, location: String?) = DeliveryEvent(text, "", location, null)

    private val bristol = GeoPoint(51.45, -2.58)
    private val swindon = GeoPoint(51.56, -1.78)
    private val koeln = GeoPoint(50.94, 6.96)
    private val bathUk = GeoPoint(51.38, -2.36)
    private val bathMaine = GeoPoint(43.91, -69.82)

    // Newest first, as the app stores them.
    private val events = listOf(
        event("Out for delivery", "Bristol Delivery Office"),
        event("Arrived", "Bristol Delivery Office"),
        event("Sorted", null),
        event("Sorted", "Swindon Mail Centre"),
        event("Mystery", "Nowhere Hub"),
        event("Dispatched", "  Koeln, Germany "),
    )
    private val coords = mapOf(
        "Bristol Delivery Office" to listOf(bristol),
        "Swindon Mail Centre" to listOf(swindon),
        "Koeln, Germany" to listOf(koeln),
        "Nowhere Hub" to emptyList(),
    )

    @Test
    fun looksUpEachPlaceOnce() {
        assertEquals(
            listOf("Bristol Delivery Office", "Swindon Mail Centre", "Nowhere Hub", "Koeln, Germany"),
            MapRoute.locationsToLookUp(events),
        )
    }

    @Test
    fun stopsRunOldestFirstAndSkipUnknownPlaces() {
        val stops = MapRoute.stops(events, coords)
        assertEquals(listOf("Koeln, Germany", "Swindon Mail Centre", "Bristol Delivery Office"), stops.map { it.location })
    }

    @Test
    fun repeatedScansAtOnePlaceKeepTheNewestEvent() {
        val stops = MapRoute.stops(events, coords)
        assertEquals("Out for delivery", stops.last().event.text)
    }

    @Test
    fun differentNamesForTheSameSpotAreOneStopNamedAfterTheNewestScan() {
        val e = listOf(event("b", "Bristol"), event("a", "Bristol Delivery Office"))
        val stops = MapRoute.stops(e, mapOf("Bristol" to listOf(bristol), "Bristol Delivery Office" to listOf(bristol)))
        assertEquals(1, stops.size)
        assertEquals("b", stops.single().event.text)
        assertEquals("Bristol", stops.single().location)
    }

    @Test
    fun noLocationsMeansNoStops() {
        assertEquals(emptyList<RouteStop>(), MapRoute.stops(listOf(event("x", null)), emptyMap()))
    }

    @Test
    fun ambiguousNamePicksTheMatchNearestTheRoute() {
        // The geocoder offered Bath, Maine first; the route is in the UK.
        val e = listOf(event("Delivered", "Bath"), event("Out for delivery", "Bristol Depot"), event("Sorted", "Swindon"))
        val stops = MapRoute.stops(
            e,
            mapOf("Bath" to listOf(bathMaine, bathUk), "Bristol Depot" to listOf(bristol), "Swindon" to listOf(swindon)),
        )
        assertEquals(bathUk, stops.last().point)
    }

    @Test
    fun ambiguousNameWithNothingToCompareTakesTheFirstMatch() {
        val stops = MapRoute.stops(listOf(event("x", "Bath")), mapOf("Bath" to listOf(bathMaine, bathUk)))
        assertEquals(bathMaine, stops.single().point)
    }

    @Test
    fun aLeapToAnotherContinentAndBackIsDropped() {
        val e = listOf(event("c", "Bristol Depot"), event("b", "Bath"), event("a", "Swindon"))
        val stops = MapRoute.stops(
            e,
            mapOf("Bristol Depot" to listOf(bristol), "Bath" to listOf(bathMaine), "Swindon" to listOf(swindon)),
        )
        assertEquals(listOf("Swindon", "Bristol Depot"), stops.map { it.location })
    }

    @Test
    fun genuineLongJourneysAreKept() {
        val shenzhen = GeoPoint(22.54, 114.06)
        val e = listOf(event("c", "Bristol"), event("b", "Koeln"), event("a", "Shenzhen"))
        val stops = MapRoute.stops(
            e,
            mapOf("Bristol" to listOf(bristol), "Koeln" to listOf(koeln), "Shenzhen" to listOf(shenzhen)),
        )
        assertEquals(3, stops.size)
    }
}
