package com.ricmakepeace.courier.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume

/**
 * Turns carrier location names ("Bristol Delivery Office") into coordinates with Android's
 * built-in geocoder (free, no key). Each name is looked up once and kept in a file with up to
 * [MAX_RESULTS] matches, so [MapRoute] can pick the one that fits the route. Names that found
 * nothing are tried again after [MISS_RETRY_MS], in case the answer was down to a bad connection.
 */
class PlaceLookup private constructor(context: Context) {

    private sealed interface Entry
    private data class Found(val points: List<GeoPoint>) : Entry
    private data class Missed(val at: Long) : Entry

    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "places.json")
    /** Guards [cache] and the file; never held while the geocoder is working. */
    private val mutex = Mutex()
    private var cache: MutableMap<String, Entry>? = null
    private val parallel = Semaphore(4)

    /** Possible coordinates for each name, best first; empty where nothing is known (yet). */
    suspend fun lookUp(names: List<String>): Map<String, List<GeoPoint>> {
        val now = System.currentTimeMillis()
        val todo = mutex.withLock {
            val known = loadedCache()
            names.filter { name ->
                when (val e = known[name]) {
                    null -> true
                    is Missed -> now - e.at > MISS_RETRY_MS
                    is Found -> false
                }
            }
        }

        if (todo.isNotEmpty() && Geocoder.isPresent()) {
            val geocoder = Geocoder(appContext)
            val results = coroutineScope {
                todo.map { name ->
                    async {
                        // A failed call (e.g. offline) isn't an answer: leave it for next time.
                        parallel.withPermit { runCatching { name to geocode(geocoder, name) }.getOrNull() }
                    }
                }.awaitAll().filterNotNull()
            }
            if (results.isNotEmpty()) mutex.withLock {
                val known = loadedCache()
                for ((name, points) in results) known[name] = if (points.isEmpty()) Missed(now) else Found(points)
                withContext(Dispatchers.IO) { writeFileAtomically(file, toJson(known).toString()) }
            }
        }

        return mutex.withLock {
            val known = loadedCache()
            names.associateWith { (known[it] as? Found)?.points.orEmpty() }
        }
    }

    private suspend fun loadedCache(): MutableMap<String, Entry> =
        cache ?: withContext(Dispatchers.IO) { load() }.also { cache = it }

    private suspend fun geocode(geocoder: Geocoder, name: String): List<GeoPoint> {
        val addresses: List<Address> = if (Build.VERSION.SDK_INT >= 33) {
            suspendCancellableCoroutine { cont ->
                geocoder.getFromLocationName(name, MAX_RESULTS, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (cont.isActive) cont.resume(addresses)
                    }

                    override fun onError(errorMessage: String?) {
                        if (cont.isActive) cont.resumeWith(Result.failure(java.io.IOException(errorMessage)))
                    }
                })
            }
        } else {
            @Suppress("DEPRECATION")
            runInterruptible(Dispatchers.IO) { geocoder.getFromLocationName(name, MAX_RESULTS) }.orEmpty()
        }
        return addresses.filter { it.hasLatitude() && it.hasLongitude() }.map { GeoPoint(it.latitude, it.longitude) }.distinct()
    }

    /**
     * Format: name → {"p": [[lat, lon], …]} or {"miss": epochMs}. Older files stored a single
     * {"lat", "lon"}, or null for a miss; the miss is tried again straight away.
     */
    private fun load(): MutableMap<String, Entry> = runCatching {
        val o = JSONObject(file.readText())
        val out = HashMap<String, Entry>()
        for (key in o.keys()) {
            val v = o.optJSONObject(key)
            out[key] = when {
                v == null -> Missed(0)
                v.has("p") -> v.getJSONArray("p").let { arr ->
                    Found((0 until arr.length()).map { i -> arr.getJSONArray(i).let { GeoPoint(it.getDouble(0), it.getDouble(1)) } })
                }
                v.has("lat") -> Found(listOf(GeoPoint(v.getDouble("lat"), v.getDouble("lon"))))
                else -> Missed(v.optLong("miss"))
            }
        }
        out
    }.getOrElse { HashMap() }

    private fun toJson(map: Map<String, Entry>) = JSONObject().apply {
        for ((name, entry) in map) {
            put(name, when (entry) {
                is Found -> JSONObject().put("p", JSONArray(entry.points.map { JSONArray().put(it.lat).put(it.lon) }))
                is Missed -> JSONObject().put("miss", entry.at)
            })
        }
    }

    companion object {
        private const val MAX_RESULTS = 5
        private const val MISS_RETRY_MS = 3 * 24 * 60 * 60 * 1000L

        @Volatile private var instance: PlaceLookup? = null
        fun get(context: Context): PlaceLookup =
            instance ?: synchronized(this) { instance ?: PlaceLookup(context).also { instance = it } }
    }
}
