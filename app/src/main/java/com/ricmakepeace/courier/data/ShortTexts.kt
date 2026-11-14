package com.ricmakepeace.courier.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** What a text is, so the AI knows how to shorten it. */
enum class ShortKind { NAME, UPDATE }

/**
 * What TalkBack reads for a text shown as [shown] (an AI-shortened version, or [full] itself).
 * Voice Access users say the words they see, so those come first (WCAG 2.5.3); the full text
 * follows, so nothing is lost. When the short text is just the start of the full one, the full
 * text already begins with what's on screen.
 */
fun spokenText(shown: String, full: String): String =
    if (full.startsWith(shown, ignoreCase = true)) full else "$shown, $full"

/**
 * Shorter versions of long delivery names and tracking updates, made by the on-device AI
 * ("Finish Dishwasher Cleaner, Lemon, For a Deep Clean" → "Finish Dishwasher Cleaner"). The screens
 * use one only where the full text would be cut off.
 *
 * Each text is asked about once and the answer kept in [file] (at most [MAX_ENTRIES], least
 * recently seen dropped first), so the same carrier wording is shortened once for every parcel.
 * An answer the checks rejected is kept as "no shorter version" so it isn't asked again; when the
 * AI gave no answer at all (off, busy, timed out) nothing is kept and it's tried another time.
 */
class ShortTexts internal constructor(
    private val file: File,
    /** A shorter text; the same text if there's no usable shorter one; null if the AI gave no answer. */
    private val shorten: suspend (ShortKind, String) -> String?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val short: String, var seen: Long)

    private val mutex = Mutex()
    private var cache: MutableMap<String, Entry>? = null

    /** Every text with a shorter version already worked out: original → short. */
    suspend fun known(): Map<String, String> = mutex.withLock { usable(loaded()) }

    /**
     * Asks the AI about each of [wanted] it hasn't answered yet, one at a time, calling [onNew] with
     * everything known after each new shorter version. Stops when its coroutine is cancelled.
     */
    suspend fun fill(wanted: List<Pair<ShortKind, String>>, onNew: (Map<String, String>) -> Unit) {
        val todo = mutex.withLock {
            val known = loaded()
            val t = now()
            // Texts still in use are kept longest; noting it once a day is plenty.
            var touched = false
            for ((_, text) in wanted) {
                val e = known[text] ?: continue
                if (t - e.seen > DAY_MS) { e.seen = t; touched = true }
            }
            if (touched) save(known)
            wanted.filter { (_, text) -> text !in known }
        }
        for ((kind, text) in todo) {
            currentCoroutineContext().ensureActive()
            val answer = shorten(kind, text) ?: continue
            val all = mutex.withLock {
                val known = loaded()
                known[text] = Entry(answer, now())
                trim(known)
                save(known)
                usable(known)
            }
            if (answer != text) onNew(all)
        }
    }

    private suspend fun loaded(): MutableMap<String, Entry> =
        cache ?: withContext(Dispatchers.IO) { read() }.also { cache = it }

    private fun read(): MutableMap<String, Entry> {
        val map = LinkedHashMap<String, Entry>()
        if (!file.exists()) return map
        runCatching {
            val texts = JSONObject(file.readText()).getJSONObject("texts")
            for (key in texts.keys()) {
                val o = texts.getJSONObject(key)
                map[key] = Entry(o.getString("s"), o.optLong("t"))
            }
        }
        return map
    }

    private suspend fun save(known: Map<String, Entry>) {
        val texts = JSONObject()
        for ((text, e) in known) texts.put(text, JSONObject().put("s", e.short).put("t", e.seen))
        val json = JSONObject().put("v", 1).put("texts", texts).toString()
        withContext(Dispatchers.IO) { runCatching { writeFileAtomically(file, json) } }
    }

    private fun trim(known: MutableMap<String, Entry>) {
        if (known.size <= MAX_ENTRIES) return
        known.entries.sortedBy { it.value.seen }.take(known.size - MAX_ENTRIES).forEach { known.remove(it.key) }
    }

    private fun usable(known: Map<String, Entry>): Map<String, String> =
        known.filter { (text, e) -> e.short != text }.mapValues { it.value.short }

    companion object {
        const val FILE_NAME = "short_texts.json"

        /**
         * For readers that must never ask the AI (the home-screen widget): [known] works as usual,
         * [fill] finds no answers and keeps nothing.
         */
        fun readOnly(file: File): ShortTexts = ShortTexts(file, { _, _ -> null })
        internal const val MAX_ENTRIES = 500
        private const val DAY_MS = 24 * 60 * 60_000L

        /** Names this long may not fit on one line in the list; shorter ones are never asked about. */
        internal const val NAME_MIN = 20

        /** Updates this long may not fit in two lines. */
        internal const val UPDATE_MIN = 40

        /** The names and latest updates in [deliveries] long enough to be worth shortening. */
        fun wanted(deliveries: List<Delivery>): List<Pair<ShortKind, String>> =
            deliveries.flatMap { d ->
                listOfNotNull(
                    d.description.takeIf { it.length > NAME_MIN }?.let { ShortKind.NAME to it },
                    d.latestEvent?.text?.takeIf { it.length > UPDATE_MIN }?.let { ShortKind.UPDATE to it },
                )
            }.distinctBy { it.second }
    }
}
