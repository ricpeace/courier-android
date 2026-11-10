package com.ricmakepeace.courier.data

import android.annotation.SuppressLint
import android.util.Log
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * The model behind [OnDeviceAi]. The real one is Gemini Nano through Android's AICore
 * ([MlKitAiEngine]); tests swap in fakes that are ready, missing or broken.
 */
interface AiEngine {
    /** One of ML Kit's [FeatureStatus] values. */
    suspend fun checkStatus(): Int

    /** The model's answer to [prompt], or null if it gave none. */
    suspend fun generate(prompt: String): String?

    /** Downloads the model into AICore (or follows a download already running). */
    fun download(): Flow<AiDownload>
}

/** Progress of a model download the user asked for. */
sealed interface AiDownload {
    /** [totalBytes] is 0 when AICore doesn't say. */
    data class Started(val totalBytes: Long) : AiDownload
    data class Progress(val bytesDownloaded: Long) : AiDownload
    data object Done : AiDownload
    data class Failed(val reason: String) : AiDownload
}

/** Gemini Nano via ML Kit GenAI. Downloads the model only through [download], i.e. when the user asks. */
private class MlKitAiEngine : AiEngine {
    private val model: GenerativeModel by lazy { Generation.getClient() }

    override suspend fun checkStatus(): Int = model.checkStatus()

    override suspend fun generate(prompt: String): String? {
        val request = generateContentRequest(TextPart(prompt)) {
            temperature = 0.1f
            maxOutputTokens = 256
        }
        return model.generateContent(request).candidates.firstOrNull()?.text
    }

    override fun download(): Flow<AiDownload> = flow {
        emitAll(
            model.download().mapNotNull { s ->
                when (s) {
                    is DownloadStatus.DownloadStarted -> AiDownload.Started(s.bytesToDownload)
                    is DownloadStatus.DownloadProgress -> AiDownload.Progress(s.totalBytesDownloaded)
                    is DownloadStatus.DownloadCompleted -> AiDownload.Done
                    is DownloadStatus.DownloadFailed -> AiDownload.Failed(s.e.message ?: "error ${s.e.errorCode}")
                    else -> null
                }
            },
        )
    }
}

/** The app logs with android.util.Log; it doesn't use Timber. */
@SuppressLint("LogNotTimber")
private fun logWarning(message: String, error: Throwable?) {
    Log.w("OnDeviceAi", message, error)
}

/** What the model found in a dispatch email or text. Every field is optional and already checked. */
data class ExtractedDelivery(
    val trackingNumber: String?,
    val carrierCode: String?,
    val description: String?,
    val postcode: String?,
)

/**
 * Optional on-device AI (Gemini Nano). Strictly an extra: everything in the app works without it,
 * and every call here returns null (or false) rather than throwing, hanging or downloading.
 *
 * - Off unless the user turns it on in Settings ([enabled]); while off, AICore is never touched.
 * - [isAvailable] asks AICore once. A "no", an error or a slow answer switches the AI off for the
 *   rest of the process (the circuit breaker), so a phone without it pays nothing after the first
 *   check. "Downloadable" or "downloading" is asked again after [RECHECK_MS].
 * - Each request has a hard time limit, and [MAX_FAILURES] failures in a row also trip the breaker.
 *   Requests run one at a time (the model handles one anyway).
 * - The model is only downloaded through [download], which only the user's tap in Settings calls.
 * - [reset] (the user switching it on again) clears the breaker for a fresh check, and [problem]
 *   says why the last check failed, for Settings.
 */
class OnDeviceAi internal constructor(
    private val enabled: () -> Boolean,
    private val engineFactory: () -> AiEngine,
    private val statusTimeoutMs: Long = STATUS_TIMEOUT_MS,
    private val generateTimeoutMs: Long = GENERATE_TIMEOUT_MS,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String, Throwable?) -> Unit = ::logWarning,
) {
    /** Calls into the SDK run here, so a stuck call can be abandoned at the time limit. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val statusLock = Mutex()
    private val generateLock = Mutex()

    @Volatile private var tripped = false
    @Volatile private var ready = false
    @Volatile private var notReadyUntil = 0L
    private var failures = 0
    @Volatile private var engine: AiEngine? = null

    /** True once the circuit breaker has switched the AI off for this process. */
    val isTripped: Boolean get() = tripped

    /** The last answer from AICore's status check (a [FeatureStatus] value), if any. */
    @Volatile private var lastStatus: Int? = null

    /** AICore said the model could be downloaded (or is downloading): Settings offers the download. */
    val isDownloadable: Boolean
        get() = !ready && !tripped && (lastStatus == FeatureStatus.DOWNLOADABLE || lastStatus == FeatureStatus.DOWNLOADING)

    /**
     * Downloads Gemini Nano into AICore, which keeps it for any app. Only for the user's own tap.
     * Never throws: problems arrive as [AiDownload.Failed]. Afterwards, [reset] and check again.
     */
    fun download(): Flow<AiDownload> = flow {
        val engine = engineOrNull() ?: return@flow emit(AiDownload.Failed("AICore isn't reachable"))
        emitAll(engine.download())
    }.catch { e ->
        if (e is CancellationException) throw e
        log("Model download failed", e)
        emit(AiDownload.Failed(e.message ?: e.toString()))
    }.flowOn(Dispatchers.Default)

    /** Why the last availability check said no, in plain words; null if it said yes or hasn't run. */
    @Volatile var problem: String? = null
        private set

    /** Forgets earlier failures so the next [isAvailable] asks AICore again. For the user's own retry. */
    suspend fun reset() {
        statusLock.withLock {
            tripped = false
            ready = false
            notReadyUntil = 0
            problem = null
            lastStatus = null
        }
        generateLock.withLock { failures = 0 }
    }

    /** True only when the user turned it on and AICore says Gemini Nano is ready on this phone. */
    suspend fun isAvailable(): Boolean {
        if (!enabled() || tripped) return false
        if (ready) return true
        return statusLock.withLock {
            when {
                tripped -> false
                ready -> true
                now() < notReadyUntil -> false
                else -> probe()
            }
        }
    }

    private suspend fun probe(): Boolean {
        var failure: String? = null
        val status = guarded(statusTimeoutMs, onFail = { failure = it }) { engineOrNull()?.checkStatus() }
        lastStatus = status
        problem = when (status) {
            FeatureStatus.AVAILABLE -> null
            FeatureStatus.DOWNLOADABLE -> "the Gemini Nano model isn't downloaded on this phone yet"
            FeatureStatus.DOWNLOADING -> "the Gemini Nano model is still downloading"
            FeatureStatus.UNAVAILABLE -> "AICore says Gemini Nano isn't available to apps on this phone"
            null -> failure ?: "AICore gave no answer"
            else -> "AICore gave an unexpected answer ($status)"
        }
        problem?.let { log("Not using on-device AI: $it", null) }
        when (status) {
            FeatureStatus.AVAILABLE -> ready = true
            // The user (or another app) may fetch the model; look again then. Never downloaded unasked.
            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> notReadyUntil = now() + RECHECK_MS
            else -> tripped = true // UNAVAILABLE, an error, a timeout or an unknown answer
        }
        return ready
    }

    /** The tracking number, carrier, description and postcode in a dispatch message, if any. */
    suspend fun extractDeliveryDetails(rawText: String, carriers: List<Carrier>): ExtractedDelivery? {
        val text = rawText.trim().take(MAX_INPUT_CHARS)
        if (text.isEmpty()) return null
        val answer = ask(AiPrompts.extraction(text, carriers)) ?: return null
        return AiPrompts.parseExtraction(answer, text, carriers)
    }

    /** One or two plain-English sentences on where the parcel is and what the latest scans mean. */
    suspend fun explainTimeline(delivery: Delivery, carrierName: String?): String? {
        if (delivery.events.isEmpty()) return null
        val answer = ask(AiPrompts.explanation(delivery, carrierName)) ?: return null
        return AiPrompts.parseExplanation(answer)
    }

    /** A carrier hub name ("LANGLEY HWDC") as "City, Country" for the geocoder; null if unsure. */
    suspend fun normalizeHubLocation(rawLocation: String, adjacentLocations: List<String>): String? {
        if (rawLocation.isBlank()) return null
        val answer = ask(AiPrompts.hubLocation(rawLocation, adjacentLocations)) ?: return null
        return AiPrompts.parseHubLocation(answer, rawLocation)
    }

    private suspend fun ask(prompt: String): String? {
        if (!isAvailable()) return null
        return generateLock.withLock {
            if (tripped) return@withLock null
            val answer = guarded(generateTimeoutMs, onFail = { log("On-device AI request failed: $it", null) }) {
                engineOrNull()?.generate(prompt)
            }
            if (answer == null) {
                if (++failures >= MAX_FAILURES) tripped = true
            } else {
                failures = 0
            }
            answer?.takeIf { it.isNotBlank() }
        }
    }

    private fun engineOrNull(): AiEngine? = engine ?: engineFactory().also { engine = it }

    /**
     * Runs [block] off the caller's thread with a hard time limit. Anything it throws (including
     * Errors such as NoClassDefFoundError on phones without AICore) becomes null, and an Error
     * trips the breaker at once. Only the caller's own cancellation is passed on.
     */
    private suspend fun <T> guarded(timeoutMs: Long, onFail: (String) -> Unit, block: suspend () -> T?): T? {
        val work = scope.async { block() }
        return try {
            withTimeoutOrNull(timeoutMs) { work.await() }.also {
                if (it == null) onFail(if (work.isActive) "AICore didn't answer within ${timeoutMs / 1000.0} s" else "AICore gave no answer")
            }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive() // the caller was cancelled: pass it on
            onFail("the AICore call was cancelled")
            null // only the SDK's own call was cancelled: just a failure
        } catch (e: Error) {
            tripped = true
            log("AICore call threw", e)
            onFail("AICore error: $e")
            null
        } catch (t: Throwable) {
            log("AICore call threw", t)
            onFail("AICore error: $t")
            null
        } finally {
            work.cancel() // abandons a call that ran past the limit
        }
    }

    companion object {
        internal const val STATUS_TIMEOUT_MS = 1_500L
        internal const val GENERATE_TIMEOUT_MS = 6_000L
        internal const val RECHECK_MS = 30 * 60_000L
        internal const val MAX_FAILURES = 3
        internal const val MAX_INPUT_CHARS = 3_000

        @Volatile private var instance: OnDeviceAi? = null

        /** The app's instance; the switch in Settings (see [DeliveryRepository.onDeviceAiEnabled]) turns it on. */
        fun get(repo: DeliveryRepository): OnDeviceAi =
            instance ?: synchronized(this) {
                instance ?: OnDeviceAi(enabled = { repo.onDeviceAiEnabled }, engineFactory = ::MlKitAiEngine)
                    .also { instance = it }
            }
    }
}

/** Prompts and answer checks, kept apart from the SDK so they can be tested on the JVM. */
internal object AiPrompts {

    private const val MAX_DESCRIPTION = 60
    private const val MAX_EXPLANATION = 400
    private const val MAX_PLACE = 80
    private const val MAX_HINT_CARRIERS = 12
    private const val MAX_EVENTS = 8
    private val FENCE = Regex("^```[a-zA-Z]*\\s*|\\s*```$")
    private val SPACES = Regex("\\s+")
    private val NO_ANSWER = setOf("", "null", "none", "unknown", "n/a", "na", "-")

    /** Looks like a dispatch email or text rather than a bare number: worth asking the model about. */
    fun looksLikeMessage(text: String): Boolean = text.trim().length > 25 && text.trim().any { it.isWhitespace() }

    fun extraction(text: String, carriers: List<Carrier>): String {
        val hints = carrierHints(text, carriers)
        return buildString {
            appendLine("Extract parcel details from this shipping notification.")
            appendLine("Reply with only a JSON object and nothing else, using exactly these keys:")
            appendLine("""{"trackingNumber": "...", "carrierCode": "...", "description": "...", "postcode": "..."}""")
            appendLine("- trackingNumber: the parcel tracking number exactly as written, or null. Not an order number or phone number.")
            if (hints.isNotEmpty()) {
                appendLine("- carrierCode: one code from this list, or null:")
                hints.forEach { appendLine("  ${it.code} = ${it.name}") }
            } else {
                appendLine("- carrierCode: the delivery company's name as written, or null.")
            }
            appendLine("- description: what was ordered, in at most 6 words, or null.")
            appendLine("- postcode: the delivery postcode or ZIP code exactly as written, or null.")
            appendLine()
            appendLine("Notification:")
            append(text)
        }
    }

    /** Carriers named in the text plus those the number format suggests, so the prompt stays short. */
    private fun carrierHints(text: String, carriers: List<Carrier>): List<Carrier> {
        if (carriers.isEmpty()) return emptyList()
        val lower = text.lowercase()
        val named = carriers.filter { c -> (listOf(c.name) + c.otherNames).any { it.length >= 3 && lower.contains(it.lowercase()) } }
        val guessed = CarrierDetector.extractFromText(text, carriers)?.let { CarrierDetector.guess(it.trackingNumber, carriers) }.orEmpty()
        return (named + guessed).distinctBy { it.code }.take(MAX_HINT_CARRIERS)
    }

    /**
     * Checks the model's JSON against the source text: a tracking number or postcode must really
     * appear in it (no invented ones), and the carrier must be one Parcel supports (by code or name).
     * Returns null if nothing usable is left.
     */
    fun parseExtraction(answer: String, source: String, carriers: List<Carrier>): ExtractedDelivery? {
        val json = jsonObjectIn(answer) ?: return null
        val compactSource = compact(source)

        val tracking = json.field("trackingNumber")
            ?.let { compact(it) }
            ?.takeIf { it.length in 6..40 && it.any(Char::isDigit) && compactSource.contains(it) }
        val carrier = json.field("carrierCode")?.let { matchCarrier(it, carriers) }
        val description = json.field("description")
            ?.replace(SPACES, " ")
            ?.trim('"', '\'', ' ', '.')
            ?.takeIf { it.isNotEmpty() && it.length <= MAX_DESCRIPTION && it.lowercase() !in NO_ANSWER }
        val postcode = json.field("postcode")
            ?.replace(SPACES, " ")?.trim()?.uppercase()
            ?.takeIf { it.length in 3..10 && it.any(Char::isDigit) && compactSource.contains(compact(it)) }

        if (tracking == null && carrier == null && description == null && postcode == null) return null
        return ExtractedDelivery(tracking, carrier, description, postcode)
    }

    private fun matchCarrier(value: String, carriers: List<Carrier>): String? {
        val v = value.trim().lowercase()
        if (v in NO_ANSWER) return null
        return (
            carriers.firstOrNull { it.code.lowercase() == v }
                ?: carriers.firstOrNull { c -> (listOf(c.name) + c.otherNames).any { it.lowercase() == v } }
            )?.code
    }

    fun explanation(delivery: Delivery, carrierName: String?): String = buildString {
        appendLine("You explain parcel tracking to the person waiting for it.")
        appendLine("In one or two short, plain-English sentences, say where the parcel is now and what happens next.")
        appendLine("Decode any carrier jargon or hub codes. Don't invent dates or places that aren't below. No lists, no markdown.")
        appendLine()
        appendLine("Carrier: ${carrierName ?: delivery.carrierCode}")
        appendLine("Status: ${delivery.status.label}")
        delivery.dateExpected?.let { appendLine("Expected: $it" + (delivery.dateExpectedEnd?.let { e -> " to $e" } ?: "")) }
        appendLine("Latest events, newest first:")
        delivery.events.take(MAX_EVENTS).forEach { e ->
            val parts = listOfNotNull(e.date.takeIf { it.isNotBlank() }, e.text.takeIf { it.isNotBlank() }, e.location, e.additional)
            appendLine("- " + parts.joinToString(" | "))
        }
    }.trimEnd()

    fun parseExplanation(answer: String): String? {
        val text = stripFences(answer)
            .lines().joinToString(" ") { it.trim().removePrefix("- ").removePrefix("* ") }
            .replace("**", "")
            .replace(SPACES, " ")
            .trim()
            .trim('"')
            .trim()
        if (text.length < 10) return null
        return if (text.length <= MAX_EXPLANATION) text else text.take(MAX_EXPLANATION).substringBeforeLast(' ') + "…"
    }

    fun hubLocation(raw: String, adjacent: List<String>): String = buildString {
        appendLine("A parcel carrier logged this scan location: \"${raw.take(MAX_PLACE)}\".")
        val nearby = adjacent.filter { it.isNotBlank() && it != raw }.take(4)
        if (nearby.isNotEmpty()) appendLine("Scans before and after it were at: ${nearby.joinToString("; ") { it.take(MAX_PLACE) }}.")
        appendLine("Which town or city is it in? Ignore depot codes and words like hub, depot or delivery office.")
        appendLine("Reply with only \"City, Country\" on one line, or UNKNOWN if you can't tell.")
    }.trimEnd()

    /** One "City, Country" line; null for no answer, an echo of the input, or anything that isn't a place. */
    fun parseHubLocation(answer: String, raw: String): String? {
        val line = stripFences(answer).lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val place = line
            .removePrefix("Answer:").removePrefix("answer:")
            .trim().trim('"', '\'', '`', '.', ' ')
            .replace(SPACES, " ")
        if (place.lowercase() in NO_ANSWER || place.contains("unknown", ignoreCase = true)) return null
        if (place.length !in 2..MAX_PLACE || place.none(Char::isLetter)) return null
        if (place.any { it in "{}[]<>|" }) return null
        if (place.equals(raw.trim(), ignoreCase = true)) return null
        return place
    }

    private fun stripFences(s: String) = s.trim().replace(FENCE, "").trim()

    private fun jsonObjectIn(answer: String): JSONObject? {
        val s = stripFences(answer)
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(s.substring(start, end + 1)) }.getOrNull()
    }

    private fun JSONObject.field(key: String): String? =
        stringOrNull(key)?.takeIf { it.lowercase() !in NO_ANSWER }

    /** Letters and digits only, upper case: how tracking numbers and postcodes are compared. */
    private fun compact(s: String) = s.uppercase().filter { it.isLetterOrDigit() }
}
