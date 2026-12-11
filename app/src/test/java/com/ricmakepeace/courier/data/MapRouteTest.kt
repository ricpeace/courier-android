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

    // Cleaning carrier location text before geocoding

    @Test
    fun cleansCarrierNoiseFromQueries() {
        assertEquals("Bristol", MapRoute.cleanLocationQuery("Hub 3 - Bristol"))
        assertEquals("Coventry", MapRoute.cleanLocationQuery("SORTING CENTRE - Coventry"))
        assertEquals("Swindon", MapRoute.cleanLocationQuery("Depot 12: Swindon"))
        assertEquals("Leeds", MapRoute.cleanLocationQuery("Leeds (Delivered to neighbour)"))
        assertEquals("Leeds", MapRoute.cleanLocationQuery("Hub 3 - Leeds (left in porch)"))
        assertEquals("Bristol Delivery Office", MapRoute.cleanLocationQuery("  Bristol   Delivery  Office "))
        assertEquals("Swindon Mail Centre", MapRoute.cleanLocationQuery("Swindon Mail Centre"))
        assertEquals("Koeln, Germany", MapRoute.cleanLocationQuery("Koeln, Germany"))
    }

    @Test
    fun aDeliveryOfficeOrMailCentreFallsBackToItsTown() {
        assertEquals(
            listOf("Docklands Delivery Office, United Kingdom", "Docklands, United Kingdom"),
            MapRoute.queriesFor(MapRoute.cleanLocationQuery("Docklands DO")),
        )
        assertEquals(
            listOf("SWINDON Mail Centre, United Kingdom", "SWINDON, United Kingdom"),
            MapRoute.queriesFor(MapRoute.cleanLocationQuery("SWINDON MC")),
        )
        assertEquals(listOf("LANGLEY, United Kingdom"), MapRoute.queriesFor("LANGLEY, United Kingdom"))
        assertEquals(listOf("Bristol Delivery Office"), MapRoute.queriesFor("Bristol Delivery Office"))
    }

    @Test
    fun aWholeCountryAnswerIsNotAPlace() {
        // What Android's geocoder gave for "Docklands, United Kingdom" on 11 Dec 2026: the UK's middle, near Moffat.
        assertEquals(true, MapRoute.isWholeCountry("Docklands, United Kingdom", "United Kingdom", null, null, null, "United Kingdom"))
        assertEquals(true, MapRoute.isWholeCountry("Nowhere, United Kingdom", null, null, null, null, "United Kingdom"))
        // A real place, or the country when the country is what was asked for.
        assertEquals(false, MapRoute.isWholeCountry("Docklands Delivery Office, United Kingdom", "Royal Mail Docklands Delivery Office", null, "Greater London", "England", "United Kingdom"))
        assertEquals(false, MapRoute.isWholeCountry("LANGLEY, United Kingdom", "Langley", null, "Berkshire", "England", "United Kingdom"))
        assertEquals(false, MapRoute.isWholeCountry("Singapore", "Singapore", null, null, null, "Singapore"))
        assertEquals(false, MapRoute.isWholeCountry("Somewhere", null, null, null, null, null))
    }

    @Test
    fun turnsRoyalMailSiteCodesIntoTheUk() {
        assertEquals("CROYDON, United Kingdom", MapRoute.cleanLocationQuery("CROYDON AMC"))
        assertEquals("LANGLEY, United Kingdom", MapRoute.cleanLocationQuery("LANGLEY HWDC"))
        assertEquals("DORCAN, United Kingdom", MapRoute.cleanLocationQuery("DORCAN PDO"))
        assertEquals("SWINDON Mail Centre, United Kingdom", MapRoute.cleanLocationQuery("SWINDON MC"))
        assertEquals("GATWICK, United Kingdom", MapRoute.cleanLocationQuery("GATWICK AMU"))
        assertEquals("CARDIFF Delivery Office, United Kingdom", MapRoute.cleanLocationQuery("CARDIFF DO (Van 4)"))
        assertEquals("Docklands Delivery Office, United Kingdom", MapRoute.cleanLocationQuery("Docklands DO"))
        assertEquals("BHAM", MapRoute.cleanLocationQuery("HUB 3 - BHAM"))
        // Only capitalised codes after a town; never the whole name, a word, or a US state.
        assertEquals("MC", MapRoute.cleanLocationQuery("MC"))
        assertEquals("Rio do", MapRoute.cleanLocationQuery("Rio do"))
        assertEquals("Washington DC", MapRoute.cleanLocationQuery("Washington DC"))
        assertEquals("SWINDONMC", MapRoute.cleanLocationQuery("SWINDONMC"))
    }

    @Test
    fun cleaningNeverLeavesNothing() {
        assertEquals("(Delivered)", MapRoute.cleanLocationQuery("(Delivered)"))
        assertEquals("Hub 3 -", MapRoute.cleanLocationQuery("Hub 3 -"))
    }

    @Test
    fun looksUpCleanedNamesButKeepsTheCarriersText() {
        val e = listOf(event("Out for delivery", "Hub 3 - Bristol (Van 12)"), event("Sorted", "Swindon Mail Centre"))
        assertEquals(listOf("Bristol", "Swindon Mail Centre"), MapRoute.locationsToLookUp(e))
        val stops = MapRoute.stops(e, mapOf("Bristol" to listOf(bristol), "Swindon Mail Centre" to listOf(swindon)))
        assertEquals(listOf("Swindon Mail Centre", "Hub 3 - Bristol (Van 12)"), stops.map { it.location })
        assertEquals(bristol, stops.last().point)
    }

    // Splitting the line at the ±180° meridian

    private fun assertPoint(expected: GeoPoint, actual: GeoPoint) {
        assertEquals(expected.lat, actual.lat, 1e-9)
        assertEquals(expected.lon, actual.lon, 1e-9)
    }

    @Test
    fun routeThatDoesNotCrossStaysWhole() {
        assertEquals(listOf(listOf(bristol, swindon, koeln)), MapRoute.routeSegments(listOf(bristol, swindon, koeln)))
        assertEquals(emptyList<List<GeoPoint>>(), MapRoute.routeSegments(emptyList()))
        assertEquals(listOf(listOf(bristol)), MapRoute.routeSegments(listOf(bristol)))
    }

    @Test
    fun eastboundCrossingSplitsAtPlus180() {
        val segments = MapRoute.routeSegments(listOf(GeoPoint(0.0, 170.0), GeoPoint(10.0, -170.0)))
        assertEquals(2, segments.size)
        assertPoint(GeoPoint(5.0, 180.0), segments[0].last())
        assertPoint(GeoPoint(5.0, -180.0), segments[1].first())
        assertEquals(GeoPoint(0.0, 170.0), segments[0].first())
        assertEquals(GeoPoint(10.0, -170.0), segments[1].last())
    }

    @Test
    fun westboundCrossingSplitsAtMinus180() {
        val segments = MapRoute.routeSegments(listOf(GeoPoint(10.0, -170.0), GeoPoint(0.0, 170.0)))
        assertEquals(2, segments.size)
        assertPoint(GeoPoint(5.0, -180.0), segments[0].last())
        assertPoint(GeoPoint(5.0, 180.0), segments[1].first())
    }

    @Test
    fun tokyoToLosAngelesAndBackCrossesTwice() {
        val tokyo = GeoPoint(35.68, 139.69)
        val la = GeoPoint(34.05, -118.24)
        val segments = MapRoute.routeSegments(listOf(tokyo, la, tokyo))
        assertEquals(3, segments.size)
        // Tokyo to +180 | -180, Los Angeles, -180 | +180 to Tokyo.
        assertEquals(listOf(2, 3, 2), segments.map { it.size })
        // Both ways cross at the same latitude.
        assertEquals(segments[0].last().lat, segments[2].first().lat, 1e-9)
        assertEquals(listOf(180.0, -180.0), listOf(segments[0].last().lon, segments[1].first().lon))
        assertEquals(listOf(-180.0, 180.0), listOf(segments[1].last().lon, segments[2].first().lon))
    }
}
