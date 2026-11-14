package com.ricmakepeace.courier.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate

/**
 * One delivery as the AI digest sees it: the name shown ([name], the AI-shortened one if known),
 * the full name too ([fullName], so the checks accept words from either), its status, and when
 * it's due in words ("expected today"), if known.
 */
data class DigestFact(
    val name: String,
    val fullName: String,
    val status: DeliveryStatus,
    val whenSpoken: String?,
)

/** A digest kept for one set of deliveries ([fingerprint]); [text] is empty when the AI's answer failed the checks. */
data class SavedDigest(val fingerprint: String, val text: String)

/**
 * The widget's one-line summary of the deliveries on the way ("Shoes arrive today; grinder ready
 * for pickup by Thursday"), written by the on-device AI while the app is open and only read by the
 * widget. Each digest is tied to a [fingerprint] of what it summed up, including the date (it says
 * "today"), so a digest that no longer matches is never shown.
 */
object Digest {
    /** With fewer deliveries on the way the widget's rows already say it all. */
    const val MIN_DELIVERIES = 2

    /** The most deliveries one digest is asked about (it has about 60 characters anyway). */
    const val MAX_DELIVERIES = 6

    /** Deliveries on the way, soonest first, as the app's list orders them (no date: Parcel's order, at the end). */
    fun activeInOrder(deliveries: List<Delivery>, today: LocalDate): List<Delivery> =
        deliveries.filter { it.status != DeliveryStatus.DELIVERED }
            .sortedBy { Dates.daysUntil(it, today) ?: Long.MAX_VALUE }

    /**
     * Identifies what a digest for [deliveries] on [today] would say: ids, names (full and the
     * short one in [shortTexts]), statuses, latest updates and expected dates of the first
     * [MAX_DELIVERIES] on the way, and the date.
     */
    fun fingerprint(deliveries: List<Delivery>, today: LocalDate, shortTexts: Map<String, String>): String {
        val text = buildString {
            append(today).append('\n')
            for (d in activeInOrder(deliveries, today).take(MAX_DELIVERIES)) {
                append(d.id).append('|').append(d.status.code).append('|')
                append(d.description).append('|').append(shortTexts[d.description]).append('|')
                append(d.latestEvent?.date).append('|').append(d.latestEvent?.text).append('|')
                append(d.dateExpected).append('|').append(d.dateExpectedEnd).append('|')
                append(d.timestampExpected).append('|').append(d.timestampExpectedEnd).append('\n')
            }
        }
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    /** What the AI is told about [deliveries]; [shortTexts] supplies shorter names where known. */
    fun facts(deliveries: List<Delivery>, shortTexts: Map<String, String>, today: LocalDate): List<DigestFact> =
        activeInOrder(deliveries, today).take(MAX_DELIVERIES).map { d ->
            DigestFact(
                name = shortTexts[d.description] ?: d.description,
                fullName = d.description,
                status = d.status,
                whenSpoken = Dates.shortWhen(d, today)?.spoken,
            )
        }
}

/**
 * The latest digest, kept in [file] so the widget can read it without the AI. Holds one entry:
 * a new set of deliveries replaces it.
 */
class DigestCache internal constructor(
    private val file: File,
    private val write: (File, String) -> Unit,
) {
    constructor(file: File) : this(file, ::writeFileAtomically)

    private val mutex = Mutex()
    private var cached: SavedDigest? = null
    private var loaded = false

    suspend fun read(): SavedDigest? = mutex.withLock { loadedLocked() }

    /**
     * Saves [digest] to the file, then to memory, so the two never disagree: the write finishes
     * even if the caller is cancelled meanwhile, and a failed write changes neither.
     */
    suspend fun save(digest: SavedDigest) = withContext(NonCancellable) {
        mutex.withLock {
            val json = JSONObject().put("v", 1).put("fp", digest.fingerprint).put("text", digest.text).toString()
            val written = withContext(Dispatchers.IO) { runCatching { write(file, json) }.isSuccess }
            if (written) {
                cached = digest
                loaded = true
            }
        }
    }

    private suspend fun loadedLocked(): SavedDigest? {
        if (!loaded) {
            cached = withContext(Dispatchers.IO) {
                runCatching {
                    if (!file.exists()) return@runCatching null
                    val o = JSONObject(file.readText())
                    SavedDigest(o.getString("fp"), o.getString("text"))
                }.getOrNull()
            }
            loaded = true
        }
        return cached
    }

    companion object {
        const val FILE_NAME = "widget_digest.json"
    }
}
