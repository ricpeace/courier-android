package com.ricmakepeace.courier.data

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class GeoPoint(val lat: Double, val lon: Double)

/** One stop on the map: a scan location (as the carrier wrote it) and the newest event that happened there. */
data class RouteStop(val location: String, val point: GeoPoint, val event: DeliveryEvent)

object MapRoute {

    /** A stop this far from both neighbours, while they're close to each other, is a bad lookup. */
    private const val SPIKE_KM = 2000.0
    private const val NEIGHBOURS_CLOSE_KM = 500.0

    /** Leading sorting-site labels: "Hub 3 - ", "SORTING CENTRE - ", "Depot 12: ", "Parcel hub – ". */
    private val SITE_PREFIX = Regex(
        "^(?:parcel\\s+)?(?:hub|depot|facility|warehouse|(?:sorting|sort|distribution|processing|mail)\\s+" +
            "(?:centre|center|facility|hub|office))(?:\\s+[#\\w]*\\d\\w*)?\\s*[-–—:]\\s*",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_NOTE = Regex("\\s*\\([^()]*\\)\\s*$")
    /**
     * Royal Mail site codes after a town: "CROYDON AMC", "LANGLEY HWDC", "DORCAN PDO". Capitals only,
     * so ordinary words aren't touched, and not DC or SC, which end US place names ("Washington DC").
     * The code says the place is in the UK, which the geocoder needs for a name like "Langley".
     */
    private val TRAILING_CODE = Regex("\\s+(AMC|AMU|HWDC|IMC|MC|NDC|PDO|RDC|WDC|DO)$")
    private const val IN_UK = ", United Kingdom"

    /**
     * The two codes the geocoder knows as places of their own: "Docklands DO" is Royal Mail
     * Docklands Delivery Office in London E14, where plain "Docklands" finds Melbourne, or the UK as
     * a whole (see [isWholeCountry]). Spelled out, with the town alone to fall back on ([queriesFor]).
     */
    private val SITE_NAMES = mapOf("DO" to "Delivery Office", "MC" to "Mail Centre")

    /**
     * What to ask the geocoder for a carrier's location text: drops sorting-site labels in front
     * ("Hub 3 - Bristol" → "Bristol"), Royal Mail site codes after the town ("LANGLEY HWDC" →
     * "LANGLEY, United Kingdom"; a delivery office or mail centre is spelled out, "Docklands DO" →
     * "Docklands Delivery Office, United Kingdom"),
     * notes in brackets at the end ("Leeds (Delivered to neighbour)" → "Leeds") and extra spaces.
     * A site whose name has no town in it ("North West Super Hub") becomes its town ([KnownSites]).
     * Falls back to the tidied text if nothing would be left.
     */
    fun cleanLocationQuery(raw: String): String {
        KnownSites.townFor(raw)?.let { return it }
        val tidy = raw.squashSpaces().trim()
        var s = tidy
        while (true) {
            val next = s.replace(TRAILING_NOTE, "").replaceFirst(SITE_PREFIX, "")
                .replace(TRAILING_CODE) { m -> SITE_NAMES[m.groupValues[1]]?.let { " $it$IN_UK" } ?: IN_UK }.trim()
            if (next == s) break
            s = next
        }
        return s.ifEmpty { tidy }
    }

    /**
     * The geocoder queries for [query] (from [cleanLocationQuery]), best first: a Royal Mail
     * delivery office or mail centre, then its town alone, for an office the map search doesn't know.
     */
    fun queriesFor(query: String): List<String> {
        for (site in SITE_NAMES.values) {
            val town = query.removeSuffix(" $site$IN_UK")
            if (town != query && town.isNotBlank()) return listOf(query, town + IN_UK)
        }
        return listOf(query)
    }

    /**
     * Whether a geocoder answer for [query] is just the country: no town, district or region, and
     * named as the country if named at all. Asked for a name it can't find, plus ", United Kingdom",
     * Android's geocoder answers with the middle of the UK (55.38, -3.44, near Moffat in Scotland),
     * which put "Docklands DO" in Scotland. Kept when the query is the country itself ("Singapore").
     */
    fun isWholeCountry(
        query: String, feature: String?, locality: String?, subAdminArea: String?, adminArea: String?, country: String?,
    ): Boolean =
        country != null && locality == null && subAdminArea == null && adminArea == null &&
            (feature == null || feature.equals(country, ignoreCase = true)) &&
            !query.trim().equals(country, ignoreCase = true)

    /**
     * Where [e] happened: the carrier's location, or for an update without one, a place its text
     * names ("Package in Romford delivery center…" → "Romford", see [PlaceInText]).
     */
    fun placeOf(e: DeliveryEvent, aiPlaces: Map<String, String> = emptyMap()): String? =
        e.location.cleaned() ?: PlaceInText.find(e.text) ?: aiPlaces[e.text]

    /** Geocoder queries worth making, in the order they appear (see [placeOf], [cleanLocationQuery]). */
    fun locationsToLookUp(events: List<DeliveryEvent>, aiPlaces: Map<String, String> = emptyMap()): List<String> =
        events.mapNotNull { placeOf(it, aiPlaces)?.let(::cleanLocationQuery) }.distinct()

    /**
     * Update texts worth asking the on-device AI about: no location and nothing the rules could
     * read, but a word that might be a name ([PlaceInText.mightNameAPlace]). Each text once.
     */
    fun textsWorthAsking(events: List<DeliveryEvent>): List<String> =
        events.filter { placeOf(it) == null && PlaceInText.mightNameAPlace(it.text) }.map { it.text }.distinct()

    /**
     * The route line as pieces that never cross the ±180° meridian. Where a leg does (a jump of
     * more than 180° in longitude, e.g. Tokyo to Los Angeles), it is cut at the meridian, with the
     * crossing latitude interpolated, so the map draws it across the Pacific rather than the world.
     */
    fun routeSegments(points: List<GeoPoint>): List<List<GeoPoint>> {
        if (points.isEmpty()) return emptyList()
        val segments = ArrayList<List<GeoPoint>>()
        var current = arrayListOf(points[0])
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            if (abs(b.lon - a.lon) > 180.0) {
                // Eastbound (170 → -170) crosses at +180; westbound (-170 → 170) at -180.
                val edge = if (a.lon > 0) 180.0 else -180.0
                val bLon = if (a.lon > 0) b.lon + 360.0 else b.lon - 360.0
                val t = (edge - a.lon) / (bLon - a.lon)
                val lat = a.lat + t * (b.lat - a.lat)
                current += GeoPoint(lat, edge)
                segments += current
                current = arrayListOf(GeoPoint(lat, -edge))
            }
            current += b
        }
        segments += current
        return segments
    }

    /**
     * Stops in date order (oldest first), from events that are newest first.
     *
     * [aiPlaces] holds places the on-device AI found in update texts ([TextPlaces]).
     * [candidates] holds each place's possible coordinates, best first; places with none are
     * skipped. Where a name has several (Bath, England or Bath, Maine), the one nearest the closest
     * unambiguous stop on the route wins. Back-to-back scans at one spot become one stop, and a
     * stop that leaps to another continent and straight back is dropped as a wrong lookup.
     */
    fun stops(
        events: List<DeliveryEvent>,
        candidates: Map<String, List<GeoPoint>>,
        aiPlaces: Map<String, String> = emptyMap(),
    ): List<RouteStop> {
        val located = events.asReversed().mapNotNull { e ->
            val name = placeOf(e, aiPlaces) ?: return@mapNotNull null
            val options = candidates[cleanLocationQuery(name)].orEmpty()
            if (options.isEmpty()) null else Triple(name, options, e)
        }
        val chosen = located.mapIndexed { i, (name, options, event) ->
            val point = if (options.size == 1) options[0] else {
                val anchor = nearestAnchor(located, i)
                if (anchor == null) options[0] else options.minBy { distanceKm(it, anchor) }
            }
            RouteStop(name, point, event)
        }
        return merge(dropSpikes(merge(chosen)))
    }

    /** The point of the unambiguous place closest in time to position [i] (earlier wins a tie). */
    private fun nearestAnchor(located: List<Triple<String, List<GeoPoint>, DeliveryEvent>>, i: Int): GeoPoint? {
        for (d in 1 until located.size) {
            located.getOrNull(i - d)?.second?.singleOrNull()?.let { return it }
            located.getOrNull(i + d)?.second?.singleOrNull()?.let { return it }
        }
        return null
    }

    /** Back-to-back stops at the same name or spot become one, carrying the newest event and its name. */
    private fun merge(stops: List<RouteStop>): List<RouteStop> {
        val out = ArrayList<RouteStop>()
        for (stop in stops) {
            val last = out.lastOrNull()
            if (last != null && (last.location == stop.location || last.point == stop.point)) {
                out[out.lastIndex] = stop
            } else {
                out += stop
            }
        }
        return out
    }

    private fun dropSpikes(stops: List<RouteStop>): List<RouteStop> =
        stops.filterIndexed { i, stop ->
            val prev = stops.getOrNull(i - 1)?.point ?: return@filterIndexed true
            val next = stops.getOrNull(i + 1)?.point ?: return@filterIndexed true
            !(distanceKm(prev, next) < NEIGHBOURS_CLOSE_KM &&
                distanceKm(stop.point, prev) > SPIKE_KM && distanceKm(stop.point, next) > SPIKE_KM)
        }

    /** Great-circle distance. */
    internal fun distanceKm(a: GeoPoint, b: GeoPoint): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(h))
    }

    private fun String?.cleaned(): String? = this?.trim()?.takeIf(String::isNotEmpty)
}
