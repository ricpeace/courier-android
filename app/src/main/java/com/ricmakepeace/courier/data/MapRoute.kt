package com.ricmakepeace.courier.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class GeoPoint(val lat: Double, val lon: Double)

/** One stop on the map: a scan location and the newest event that happened there. */
data class RouteStop(val location: String, val point: GeoPoint, val event: DeliveryEvent)

object MapRoute {

    /** A stop this far from both neighbours, while they're close to each other, is a bad lookup. */
    private const val SPIKE_KM = 2000.0
    private const val NEIGHBOURS_CLOSE_KM = 500.0

    /** Location strings worth looking up, in the order they appear. */
    fun locationsToLookUp(events: List<DeliveryEvent>): List<String> =
        events.mapNotNull { it.location.cleaned() }.distinct()

    /**
     * Stops in date order (oldest first), from events that are newest first.
     *
     * [candidates] holds each place's possible coordinates, best first; places with none are
     * skipped. Where a name has several (Bath, England or Bath, Maine), the one nearest the closest
     * unambiguous stop on the route wins. Back-to-back scans at one spot become one stop, and a
     * stop that leaps to another continent and straight back is dropped as a wrong lookup.
     */
    fun stops(events: List<DeliveryEvent>, candidates: Map<String, List<GeoPoint>>): List<RouteStop> {
        val located = events.asReversed().mapNotNull { e ->
            val name = e.location.cleaned() ?: return@mapNotNull null
            val options = candidates[name].orEmpty()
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
