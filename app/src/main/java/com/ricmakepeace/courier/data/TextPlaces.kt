package com.ricmakepeace.courier.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Places the on-device AI found in tracking updates that came without a location and that the
 * rules in [PlaceInText] couldn't read ("Handed to our partner in Leipzig for onward delivery").
 *
 * Each update text is asked about once and the answer kept in [file] (at most [MAX_ENTRIES], least
 * recently seen dropped first), so the same carrier wording is never asked about twice. "Names no
 * place" is kept too; when the AI gave no answer (off, busy, the app not in front) nothing is kept
 * and the text is tried another time. At most [MAX_ASKS] texts are asked about per call, since
 * each takes a second or two.
 */
class TextPlaces internal constructor(
    private val file: File,
    private val ask: suspend (String) -> AiReply<String?>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** [place] is empty when the AI said the text names no place. */
    private class Entry(val place: String, var seen: Long)

    private val mutex = Mutex()
    private var cache: MutableMap<String, Entry>? = null

    /** The place in each of [texts] that has one, asking the AI about up to [MAX_ASKS] new texts. */
    suspend fun places(texts: List<String>): Map<String, String> {
        if (texts.isEmpty()) return emptyMap()
        val todo = mutex.withLock {
            val known = loaded()
            val t = now()
            var touched = false
            for (text in texts) {
                val e = known[text] ?: continue
                if (t - e.seen > DAY_MS) { e.seen = t; touched = true }
            }
            if (touched) save(known)
            texts.filter { it !in known }.take(MAX_ASKS)
        }
        for (text in todo) {
            currentCoroutineContext().ensureActive()
            val reply = ask(text) as? AiReply.Answered ?: continue
            mutex.withLock {
                val known = loaded()
                known[text] = Entry(reply.value.orEmpty(), now())
                trim(known)
                save(known)
            }
        }
        return mutex.withLock {
            val known = loaded()
            texts.mapNotNull { text -> known[text]?.place?.takeIf { it.isNotEmpty() }?.let { text to it } }.toMap()
        }
    }

    private suspend fun loaded(): MutableMap<String, Entry> =
        cache ?: withContext(Dispatchers.IO) { read() }.also { cache = it }

    private fun read(): MutableMap<String, Entry> {
        val map = LinkedHashMap<String, Entry>()
        readJsonFile(file) { json ->
            val texts = json.getJSONObject("texts")
            for (key in texts.keys()) {
                val o = texts.getJSONObject(key)
                map[key] = Entry(o.getString("p"), o.optLong("t"))
            }
        }
        return map
    }

    private suspend fun save(known: Map<String, Entry>) {
        val texts = JSONObject()
        for ((text, e) in known) texts.put(text, JSONObject().put("p", e.place).put("t", e.seen))
        val json = versionedJson().put("texts", texts).toString()
        withContext(Dispatchers.IO) { runCatching { writeFileAtomically(file, json) } }
    }

    private fun trim(known: MutableMap<String, Entry>) {
        if (known.size <= MAX_ENTRIES) return
        known.entries.sortedBy { it.value.seen }.take(known.size - MAX_ENTRIES).forEach { known.remove(it.key) }
    }

    companion object {
        const val FILE_NAME = "text_places.json"
        internal const val MAX_ENTRIES = 500
        internal const val MAX_ASKS = 5
        private const val DAY_MS = 24 * 60 * 60_000L

        @Volatile private var instance: TextPlaces? = null
        fun get(context: Context): TextPlaces = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val ai = OnDeviceAi.get(DeliveryRepository.get(app))
                TextPlaces(File(app.filesDir, FILE_NAME), ai::placeInUpdateReply).also { instance = it }
            }
        }
    }
}
