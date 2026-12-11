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
 * The file keeps at most [MAX_CACHE_ENTRIES] names (see [trim]).
 */
class PlaceLookup private constructor(context: Context) {

    internal sealed interface Entry {
        /** Found: when last used for a map. Missed: when the lookup found nothing. */
        val at: Long
    }
    internal data class Found(val points: List<GeoPoint>, override val at: Long) : Entry
    internal data class Missed(override val at: Long) : Entry

    private val appContext = context.applicationContext
    /**
     * v2 since the whole-country answers ([MapRoute.isWholeCountry]) stopped counting as places:
     * the old file may hold them, so it's dropped and every place looked up again as maps open.
     */
    private val file = File(appContext.filesDir, "places-v2.json")
    private val oldFile = File(appContext.filesDir, "places.json")
    /** Guards [cache] and the file; never held while the geocoder is working. */
    private val mutex = Mutex()
    private var cache: MutableMap<String, Entry>? = null
    private val parallel = Semaphore(4)
    private val ai = OnDeviceAi.get(DeliveryRepository.get(appContext))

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
            }.let { retryWithAi(geocoder, it, names) }
            if (results.isNotEmpty()) mutex.withLock {
                val known = loadedCache()
                for ((name, points) in results) known[name] = if (points.isEmpty()) Missed(now) else Found(points, now)
                trim(known, now)
                withContext(Dispatchers.IO) { writeFileAtomically(file, toJson(known).toString()) }
            }
        }

        return mutex.withLock {
            val known = loadedCache()
            names.associateWith { name ->
                val found = known[name] as? Found
                // Note the use, so trimming keeps places still on screen (saved with the next write).
                if (found != null && found.at != now) known[name] = found.copy(at = now)
                found?.points.orEmpty()
            }
        }
    }

    /**
     * Names the geocoder couldn't place ("LANGLEY HWDC") get one more try under the town the
     * on-device AI suggests, if the user turned it on and the phone has it. Otherwise this returns
     * straight away: [OnDeviceAi.availability] says so without asking anything. A name the AI
     * couldn't be asked about now (the app wasn't in front) isn't kept as a miss, so it's tried again.
     */
    private suspend fun retryWithAi(
        geocoder: Geocoder,
        results: List<Pair<String, List<GeoPoint>>>,
        names: List<String>,
    ): List<Pair<String, List<GeoPoint>>> {
        val missed = results.filter { it.second.isEmpty() }.map { it.first }.take(MAX_AI_RETRIES)
        if (missed.isEmpty()) return results
        when (ai.availability()) {
            AiAvailability.NO -> return results
            // The AI is on but couldn't be asked just now: don't remember these misses, so it gets its go next time.
            AiAvailability.NOT_NOW -> return results.filter { it.second.isNotEmpty() }
            AiAvailability.READY -> Unit
        }
        val found = HashMap<String, List<GeoPoint>>()
        val notAsked = HashSet<String>()
        for (name in missed) {
            val i = names.indexOf(name)
            val adjacent = if (i < 0) emptyList() else names.subList((i - 2).coerceAtLeast(0), i) + names.subList(i + 1, (i + 3).coerceAtMost(names.size))
            val better = when (val reply = ai.normalizeHubLocationReply(name, adjacent)) {
                AiReply.NotNow -> { notAsked += name; continue }
                AiReply.NoAnswer -> continue
                is AiReply.Answered -> reply.value ?: continue
            }
            runCatching { geocode(geocoder, better) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { found[name] = it }
        }
        if (found.isEmpty() && notAsked.isEmpty()) return results
        return results.filter { it.first !in notAsked }.map { (name, points) -> name to (found[name] ?: points) }
    }

    private suspend fun loadedCache(): MutableMap<String, Entry> =
        cache ?: withContext(Dispatchers.IO) { load() }.also { cache = it }

    /**
     * Possible coordinates for [name], trying each of its queries in turn ([MapRoute.queriesFor]),
     * and never just the country ([MapRoute.isWholeCountry]).
     */
    private suspend fun geocode(geocoder: Geocoder, name: String): List<GeoPoint> {
        for (query in MapRoute.queriesFor(name)) {
            val found = geocodeOnce(geocoder, query)
                .filterNot { MapRoute.isWholeCountry(query, it.featureName, it.locality, it.subAdminArea, it.adminArea, it.countryName) }
                .filter { it.hasLatitude() && it.hasLongitude() }
                .map { GeoPoint(it.latitude, it.longitude) }
                .distinct()
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    private suspend fun geocodeOnce(geocoder: Geocoder, name: String): List<Address> {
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
        return addresses
    }

    /**
     * Format: name → {"p": [[lat, lon], …], "t": lastUsedMs} or {"miss": epochMs}. Older files had
     * no "t" (treated as long unused), or stored a single {"lat", "lon"}, or null for a miss (tried
     * again straight away).
     */
    private fun load(): MutableMap<String, Entry> = loadCurrent().also { oldFile.delete() }

    private fun loadCurrent(): MutableMap<String, Entry> = readJsonFile(file) { o ->
        val out = HashMap<String, Entry>()
        for (key in o.keys()) {
            val v = o.optJSONObject(key)
            out[key] = when {
                v == null -> Missed(0)
                v.has("p") -> v.getJSONArray("p").let { arr ->
                    Found(
                        (0 until arr.length()).map { i -> arr.getJSONArray(i).let { GeoPoint(it.getDouble(0), it.getDouble(1)) } },
                        v.optLong("t"),
                    )
                }
                v.has("lat") -> Found(listOf(GeoPoint(v.getDouble("lat"), v.getDouble("lon"))), 0)
                else -> Missed(v.optLong("miss"))
            }
        }
        out
    } ?: HashMap()

    private fun toJson(map: Map<String, Entry>) = JSONObject().apply {
        for ((name, entry) in map) {
            put(name, when (entry) {
                is Found -> JSONObject()
                    .put("p", JSONArray(entry.points.map { JSONArray().put(it.lat).put(it.lon) }))
                    .put("t", entry.at)
                is Missed -> JSONObject().put("miss", entry.at)
            })
        }
    }

    companion object {
        private const val MAX_RESULTS = 5
        /** At most this many unplaced names per lookup are passed to the on-device AI (each takes a second or two). */
        private const val MAX_AI_RETRIES = 5
        private const val MISS_RETRY_MS = 3 * 24 * 60 * 60 * 1000L
        internal const val MAX_CACHE_ENTRIES = 500

        /**
         * Keeps the cache bounded. Misses past their retry time go first (they mean the same as no
         * entry), then, while over [max], other misses oldest first, then the least recently used places.
         */
        internal fun trim(map: MutableMap<String, Entry>, now: Long, max: Int = MAX_CACHE_ENTRIES) {
            map.values.removeAll { it is Missed && now - it.at > MISS_RETRY_MS }
            val excess = map.size - max
            if (excess <= 0) return
            map.entries
                .sortedWith(compareBy({ it.value is Found }, { it.value.at }))
                .take(excess)
                .forEach { map.remove(it.key) }
        }

        @Volatile private var instance: PlaceLookup? = null
        fun get(context: Context): PlaceLookup =
            instance ?: synchronized(this) { instance ?: PlaceLookup(context).also { instance = it } }
    }
}
