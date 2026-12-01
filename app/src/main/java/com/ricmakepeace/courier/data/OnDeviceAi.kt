package com.ricmakepeace.courier.data

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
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

/**
 * AICore declined for now rather than failed: the app isn't in the foreground (AICore only runs
 * inference for the top foreground app), it's busy, or the app's battery quota is used up. Not a
 * reason to switch the AI off: [OnDeviceAi] just gives no answer and tries again another time.
 */
class AiNotNowException(cause: Throwable) : Exception(cause.message, cause)

/** AICore's "not now" answers (see [AiNotNowException]). */
private val NOT_NOW_CODES = setOf(
    GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED,
    GenAiException.ErrorCode.BUSY,
    GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED,
)

/** AICore's "never on this device" answers, for [OnDeviceAi.deviceSupport]. */
private val UNSUPPORTED_CODES = setOf(
    GenAiException.ErrorCode.NOT_SUPPORTED,
    GenAiException.ErrorCode.AICORE_INCOMPATIBLE,
)

/** ML Kit's "not now" error in [e] or its causes, if that's what [e] is; null for a real failure. */
internal fun notNowCause(e: Throwable): GenAiException? =
    generateSequence(e) { it.cause }.take(5).filterIsInstance<GenAiException>().firstOrNull()?.takeIf { it.errorCode in NOT_NOW_CODES }

/** Rethrows ML Kit's "not now" errors (also when wrapped) as [AiNotNowException]. Internal for tests. */
internal inline fun <T> notNowAware(block: () -> T): T =
    try {
        block()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        throw notNowCause(e)?.let(::AiNotNowException) ?: e
    }

/**
 * True while this app is the foreground app (an activity on screen), by the process importance
 * AICore itself goes by. AICore refuses inference otherwise, so [OnDeviceAi] doesn't ask: a widget
 * update or background check never reaches it.
 */
internal fun appInForeground(): Boolean = runCatching {
    val info = ActivityManager.RunningAppProcessInfo()
    ActivityManager.getMyMemoryState(info)
    info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
}.getOrDefault(false)

/**
 * Whether the AI may be asked now. The process importance ([importanceForeground]) is the rule,
 * but it can lag the activity lifecycle by a moment, e.g. on a cold start from a share, when the
 * first request is made while the activity is still being created. So [await] waits up to
 * [maxWaitMs] for it while the app is starting or open ([processStarted], or no activity has
 * started yet: [everStarted] false), and refuses at once in the background after the app was open.
 */
internal class ForegroundGate(
    private val importanceForeground: () -> Boolean,
    private val processStarted: () -> Boolean,
    private val everStarted: () -> Boolean,
    private val maxWaitMs: Long = 1_000,
    private val pollMs: Long = 50,
) {
    /** The importance right now, without waiting. */
    fun isForeground(): Boolean = importanceForeground()

    /** Off the main thread: reading the importance is a call to the system (IPC). */
    suspend fun await(): Boolean = withContext(Dispatchers.Default) {
        if (importanceForeground()) return@withContext true
        if (everStarted() && !processStarted()) return@withContext false
        withTimeoutOrNull(maxWaitMs) {
            while (!importanceForeground()) delay(pollMs)
            true
        } ?: false
    }

    companion object {
        /** The app's gate: importance, plus the app-wide lifecycle (ProcessLifecycleOwner). */
        fun forApp(): ForegroundGate {
            val lifecycle = ProcessLifecycleOwner.get().lifecycle
            val started = AtomicBoolean(false)
            val watch = Runnable {
                lifecycle.addObserver(object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) {
                        started.set(true)
                    }
                })
            }
            // Observers are added on the main thread; one added later still hears about a start already made.
            if (Looper.myLooper() == Looper.getMainLooper()) watch.run() else Handler(Looper.getMainLooper()).post(watch)
            return ForegroundGate(
                importanceForeground = ::appInForeground,
                processStarted = { lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) },
                everStarted = { started.get() },
            )
        }
    }
}

/**
 * The AI's answer, or why there's none. Callers that remember a "no" (a map place it couldn't
 * find, a text with no shorter version) must only do so for [Answered]: [NotNow] means AICore
 * couldn't be asked at the moment (the app isn't in front, or it's busy), so ask again later.
 */
sealed interface AiReply<out T> {
    /** The model answered; [value] is null when its answer held nothing usable. */
    data class Answered<T>(val value: T) : AiReply<T>

    /** Off, unavailable on this phone, or the request failed. */
    data object NoAnswer : AiReply<Nothing>

    /** Couldn't be asked now; try again when the app is in front. */
    data object NotNow : AiReply<Nothing>
}

/**
 * After this reply, whether to wait for the app to come to the front and ask again: only for a
 * [AiReply.NotNow] that came from the app not being in front ([inForegroundNow] false). AICore
 * being busy or out of quota while the app is open isn't fixed by waiting for a resume.
 */
fun AiReply<*>.worthAskingOnResume(inForegroundNow: Boolean): Boolean = this == AiReply.NotNow && !inForegroundNow

/** The value of an [AiReply.Answered], else null. */
val <T> AiReply<T>.valueOrNull: T? get() = (this as? AiReply.Answered<T>)?.value

/** Whether [OnDeviceAi] can be asked: [NOT_NOW] while the app isn't in front (no verdict yet). */
enum class AiAvailability { READY, NOT_NOW, NO }

/**
 * Gemini Nano via ML Kit GenAI. Downloads the model only through [download], i.e. when the user asks.
 * Internal (not private) so the on-device eval in androidTest can run the real model.
 */
internal class MlKitAiEngine : AiEngine {
    private val model: GenerativeModel by lazy { Generation.getClient() }

    override suspend fun checkStatus(): Int = notNowAware { model.checkStatus() }

    override suspend fun generate(prompt: String): String? {
        val request = generateContentRequest(TextPart(prompt)) {
            temperature = 0.1f
            maxOutputTokens = 256
        }
        return notNowAware { model.generateContent(request) }.candidates.firstOrNull()?.text
    }

    override fun download(): Flow<AiDownload> = flow {
        emitAll(
            model.download().map { s ->
                when (s) {
                    is DownloadStatus.DownloadStarted -> AiDownload.Started(s.bytesToDownload)
                    is DownloadStatus.DownloadProgress -> AiDownload.Progress(s.totalBytesDownloaded)
                    is DownloadStatus.DownloadCompleted -> AiDownload.Done
                    is DownloadStatus.DownloadFailed -> AiDownload.Failed(s.e.message ?: "error ${s.e.errorCode}")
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
 * - Only while the app is in the foreground ([awaitForeground], see [ForegroundGate]): AICore
 *   refuses inference for apps in the background (BACKGROUND_USE_BLOCKED). Asked from the
 *   background, it answers [AiReply.NotNow] without touching AICore, and AICore's own "not now"
 *   answers ([AiNotNowException]) never count as failures, so neither can switch the AI off.
 */
class OnDeviceAi internal constructor(
    private val enabled: () -> Boolean,
    private val engineFactory: () -> AiEngine,
    private val statusTimeoutMs: Long = STATUS_TIMEOUT_MS,
    private val generateTimeoutMs: Long = GENERATE_TIMEOUT_MS,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String, Throwable?) -> Unit = ::logWarning,
    /** The app is in front right now (no waiting): used to judge a failure. */
    private val inForeground: () -> Boolean = { true },
    /** The app is in front, waiting a moment for it if it's just opening. */
    private val awaitForeground: suspend () -> Boolean = { inForeground() },
) {
    /**
     * The app is in front right now. After an [AiReply.NotNow], false means the app wasn't in
     * front (worth asking again once it is); true means AICore itself was busy or out of quota.
     * Asks [inForeground] off the caller's (often the main) thread: it's a call to the system.
     */
    suspend fun isInForegroundNow(): Boolean = withContext(Dispatchers.Default) { inForeground() }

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

    /**
     * Whether this device can run Gemini Nano at all, so Settings can grey the switch out. Asked
     * even while the AI is switched off: it asks Android's AICore about the device and sends
     * nothing about deliveries. False only for a firm no: AICore says UNAVAILABLE or not supported,
     * or isn't there. Null when it couldn't tell (slow, busy, app not in front), so the switch stays
     * usable. "Not downloaded yet" counts as supported.
     */
    suspend fun deviceSupport(): Boolean? {
        if (!awaitForeground()) return null
        val work = scope.async { engineOrNull()?.checkStatus() }
        return try {
            when (withTimeoutOrNull(statusTimeoutMs) { work.await() }) {
                null -> null
                FeatureStatus.UNAVAILABLE -> false
                else -> true
            }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (e: LinkageError) {
            false // the AICore classes aren't on this device
        } catch (t: Throwable) {
            val code = generateSequence(t) { it.cause }.take(5).filterIsInstance<GenAiException>().firstOrNull()?.errorCode
            log("Gemini Nano support check: ${code ?: t}", t)
            if (code in UNSUPPORTED_CODES) false else null
        } finally {
            work.cancel()
        }
    }

    /** True only when the user turned it on, the app is in front, and AICore says Gemini Nano is ready. */
    suspend fun isAvailable(): Boolean = availability() == AiAvailability.READY

    /** As [isAvailable], telling "not now" (the app isn't in front: no verdict) apart from "no". */
    suspend fun availability(): AiAvailability {
        if (!enabled() || tripped) return AiAvailability.NO
        // From the background AICore can't be asked (and a check there would tell nothing).
        if (!awaitForeground()) return AiAvailability.NOT_NOW
        if (ready) return AiAvailability.READY
        return statusLock.withLock {
            when {
                tripped -> AiAvailability.NO
                ready -> AiAvailability.READY
                now() < notReadyUntil -> AiAvailability.NO
                else -> probe()
            }
        }
    }

    private suspend fun probe(): AiAvailability {
        var failure: String? = null
        var notNow = false
        val status = guarded(statusTimeoutMs, onFail = { failure = it }, onNotNow = { notNow = true }) { engineOrNull()?.checkStatus() }
        // AICore said "not now", or the app left the foreground during the check: no verdict, ask again next time.
        if (notNow || (status == null && !isInForegroundNow())) return AiAvailability.NOT_NOW
        lastStatus = status
        problem = when (status) {
            FeatureStatus.AVAILABLE -> null
            FeatureStatus.DOWNLOADABLE -> "the Gemini Nano model isn't downloaded on this device yet"
            FeatureStatus.DOWNLOADING -> "the Gemini Nano model is still downloading"
            FeatureStatus.UNAVAILABLE -> "AICore says Gemini Nano isn't available to apps on this device"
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
        return if (ready) AiAvailability.READY else AiAvailability.NO
    }

    /**
     * The tracking number, carrier, description and postcode in a dispatch message, if any, or
     * [AiReply.NotNow] when the AI couldn't be asked now.
     */
    suspend fun extractDeliveryDetailsReply(rawText: String, carriers: List<Carrier>): AiReply<ExtractedDelivery?> {
        val text = rawText.trim().take(MAX_INPUT_CHARS)
        if (text.isEmpty()) return AiReply.NoAnswer
        return ask(AiPrompts.extraction(text, carriers)).map { AiPrompts.parseExtraction(it, text, carriers) }
    }

    /**
     * A shorter [text] (a delivery name or tracking update) for where the full one won't fit.
     * The same [text] when the model's answer failed the checks; null when the AI gave no answer.
     */
    suspend fun shorten(kind: ShortKind, text: String): String? {
        if (text.isBlank()) return null
        val answer = ask(AiPrompts.shortening(kind, text.trim().take(MAX_SHORTEN_CHARS))).valueOrNull ?: return null
        return AiPrompts.parseShortening(kind, answer, text) ?: text
    }

    /**
     * A one-line summary of the deliveries on the way, for the widget (see [Digest]). Empty when
     * the model's answer failed the checks (so the caller can stop asking about the same set);
     * null when the AI gave no answer.
     */
    suspend fun digest(facts: List<DigestFact>): String? {
        if (facts.isEmpty()) return null
        val answer = ask(AiPrompts.digest(facts)).valueOrNull ?: return null
        return AiPrompts.parseDigest(answer, facts) ?: ""
    }

    /**
     * A carrier hub name ("LANGLEY HWDC") as "City, Country" for the geocoder; null if unsure, or
     * [AiReply.NotNow] when the AI couldn't be asked now.
     */
    suspend fun normalizeHubLocationReply(rawLocation: String, adjacentLocations: List<String>): AiReply<String?> {
        if (rawLocation.isBlank()) return AiReply.NoAnswer
        return ask(AiPrompts.hubLocation(rawLocation, adjacentLocations)).map { AiPrompts.parseHubLocation(it, rawLocation) }
    }

    /**
     * The town or city a tracking update says the parcel is at or came from, as "City, Country",
     * for updates the rules in [PlaceInText] couldn't read; null if it names none (or only where
     * the parcel is going), or [AiReply.NotNow] when the AI couldn't be asked now.
     */
    suspend fun placeInUpdateReply(updateText: String): AiReply<String?> {
        val text = updateText.trim().take(MAX_UPDATE_CHARS)
        if (text.isEmpty()) return AiReply.NoAnswer
        return ask(AiPrompts.placeInUpdate(text)).map { AiPrompts.parsePlaceInUpdate(it, text) }
    }

    private inline fun <T> AiReply<String>.map(parse: (String) -> T): AiReply<T> = when (this) {
        is AiReply.Answered -> AiReply.Answered(parse(value))
        AiReply.NoAnswer -> AiReply.NoAnswer
        AiReply.NotNow -> AiReply.NotNow
    }

    private suspend fun ask(prompt: String): AiReply<String> {
        when (availability()) {
            AiAvailability.NO -> return AiReply.NoAnswer
            AiAvailability.NOT_NOW -> return AiReply.NotNow
            AiAvailability.READY -> Unit
        }
        return generateLock.withLock {
            if (tripped) return@withLock AiReply.NoAnswer
            if (!isInForegroundNow()) return@withLock AiReply.NotNow
            var notNow = false
            val answer = guarded(
                generateTimeoutMs,
                onFail = { log("On-device AI request failed: $it", null) },
                onNotNow = { notNow = true },
            ) {
                engineOrNull()?.generate(prompt)
            }
            when {
                // AICore declined for now: neither a failure nor a success.
                notNow -> AiReply.NotNow
                // A failure after the app left the foreground (AICore stops serving it) doesn't count either.
                answer == null && !isInForegroundNow() -> AiReply.NotNow
                answer == null -> {
                    if (++failures >= MAX_FAILURES) tripped = true
                    AiReply.NoAnswer
                }
                else -> {
                    failures = 0
                    if (answer.isBlank()) AiReply.NoAnswer else AiReply.Answered(answer)
                }
            }
        }
    }

    private fun engineOrNull(): AiEngine? = engine ?: engineFactory().also { engine = it }

    /**
     * Runs [block] off the caller's thread with a hard time limit. Anything it throws (including
     * Errors such as NoClassDefFoundError on phones without AICore) becomes null, and an Error
     * trips the breaker at once. Only the caller's own cancellation is passed on.
     */
    private suspend fun <T> guarded(
        timeoutMs: Long,
        onFail: (String) -> Unit,
        onNotNow: () -> Unit = {},
        block: suspend () -> T?,
    ): T? {
        val work = scope.async { block() }
        return try {
            withTimeoutOrNull(timeoutMs) { work.await() }.also {
                if (it == null) onFail(if (work.isActive) "AICore didn't answer within ${timeoutMs / 1000.0} s" else "AICore gave no answer")
            }
        } catch (e: AiNotNowException) {
            log("AICore declined for now", e)
            onNotNow()
            null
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
        internal const val MAX_SHORTEN_CHARS = 300
        /** Tracking updates are a line or two; anything longer is cut before asking where it was. */
        internal const val MAX_UPDATE_CHARS = 300

        @Volatile private var instance: OnDeviceAi? = null

        /** The app's instance; the switch in Settings (see [DeliveryRepository.onDeviceAiEnabled]) turns it on. */
        fun get(repo: DeliveryRepository): OnDeviceAi =
            instance ?: synchronized(this) {
                instance ?: OnDeviceAi(
                    enabled = { repo.onDeviceAiEnabled },
                    engineFactory = ::MlKitAiEngine,
                    inForeground = ::appInForeground,
                    awaitForeground = ForegroundGate.forApp()::await,
                ).also { instance = it }
            }
    }
}

/** Prompts and answer checks, kept apart from the SDK so they can be tested on the JVM. */
internal object AiPrompts {

    private const val MAX_DESCRIPTION = 60
    private const val MAX_NAME_WORDS = 5
    private const val MAX_UPDATE_WORDS = 7
    private const val MAX_SHORT_CHARS = 50
    private const val MAX_PLACE = 80
    private const val MAX_HINT_CARRIERS = 12
    private val FENCE = Regex("^```[a-zA-Z]*\\s*|\\s*```$")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
    private val NO_ANSWER = setOf("", "null", "none", "unknown", "n/a", "na", "-")
    /**
     * Words a shortened text may use even if the source didn't ("Your item has arrived" → "Parcel has arrived").
     * Never a status, time or date word ("delivered", "out", "today"): those could change what the update says.
     */
    private val SMALL_WORDS = setOf(
        "parcel", "package", "item", "order", "is", "at", "the", "a", "an", "in", "to", "on", "for", "of", "and",
        "with", "by", "from", "has", "been", "was",
    )
    /** Words that say something didn't happen. Internal for the on-device eval's scorecard. */
    internal val NEGATIONS = setOf(
        "not", "no", "unable", "cannot", "cant", "couldnt", "didnt", "wasnt", "isnt", "wont", "never",
        "failed", "missed", "unsuccessful", "attempted", "delayed", "held", "returned", "refused",
    )
    /**
     * The [NEGATIONS] that only say something didn't happen, so one may stand in for another
     * ("unable to deliver" → "not delivered"). Ones that name a status ("returned", "held") may not.
     */
    private val PLAIN_NEGATIONS = setOf(
        "not", "no", "unable", "cannot", "cant", "couldnt", "didnt", "wasnt", "isnt", "wont", "never", "failed", "unsuccessful",
    )
    private val POSSESSIVE = Regex("['’]s\\b")
    /** Text just before a number that says it is an order, invoice or phone number, not a tracking number. */
    private val REFERENCE_LABEL = Regex("(?:^|[^\\p{L}])(?:order(?: no| number| id)?|invoice(?: no| number)?|tel|phone)$")
    private const val LABEL_LOOKBACK = 24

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
        val named = carriers.filter { CarrierDetector.isNamedIn(text, it) }
        val guessed = CarrierDetector.extractFromText(text, carriers)?.let { CarrierDetector.guess(it.trackingNumber, carriers) }.orEmpty()
        return (named + guessed).distinctBy { it.code }.take(MAX_HINT_CARRIERS)
    }

    /**
     * Checks the model's JSON against the source text: a tracking number or postcode must really
     * appear in it (no invented ones), and the carrier must be one Parcel supports (by code or name).
     * A tracking number must also be a whole number in the text, not an order or phone number
     * (see [isTrackingNumberIn]). Returns null if nothing usable is left.
     */
    fun parseExtraction(answer: String, source: String, carriers: List<Carrier>): ExtractedDelivery? {
        val json = jsonObjectIn(answer) ?: return null
        val compactSource = compact(source)

        val tracking = json.field("trackingNumber")
            ?.let { compact(it) }
            ?.takeIf { it.length in 6..40 && it.any(Char::isDigit) && isTrackingNumberIn(it, source) }
        val carrier = json.field("carrierCode")?.let { matchCarrier(it, carriers) }
        val description = json.field("description")
            ?.squashSpaces()
            ?.trim('"', '\'', ' ', '.')
            ?.takeIf { it.isNotEmpty() && it.length <= MAX_DESCRIPTION && it.lowercase() !in NO_ANSWER }
        val postcode = json.field("postcode")
            ?.squashSpaces()?.trim()?.uppercase()
            ?.takeIf { it.length in 3..10 && it.any(Char::isDigit) && compactSource.contains(compact(it)) }

        if (tracking == null && carrier == null && description == null && postcode == null) return null
        return ExtractedDelivery(tracking, carrier, description, postcode)
    }

    /**
     * True when [number] (compacted) is written in [source] as a whole number: spaces, dashes, dots or
     * slashes may split it, but it may not start or end inside a word ("12345678" isn't in "AB12345678").
     * A number in a known carrier format with letters (AB123456789GB, 1Z…) is then accepted. Any
     * other must appear at least once without an order, invoice or phone label just before it, and
     * must not be just a piece of the longer number the rule-based detector finds in the text.
     */
    private fun isTrackingNumberIn(number: String, source: String): Boolean {
        val pattern = number.toCharArray().joinToString("[\\s\\-./]{0,2}") { Regex.escape(it.toString()) }
        val places = Regex("(?<![\\p{L}\\p{N}])$pattern(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).findAll(source).toList()
        if (places.isEmpty()) return false
        if (number.any(Char::isLetter) && CarrierDetector.guess(number).isNotEmpty()) return true
        if (places.all { labelledAsReference(source, it.range.first) }) return false
        val found = CarrierDetector.extractFromText(source)?.trackingNumber
        return found == null || found == number || !found.contains(number)
    }

    private fun labelledAsReference(source: String, start: Int): Boolean {
        val before = source.substring((start - LABEL_LOOKBACK).coerceAtLeast(0), start)
            .lowercase()
            .trimEnd { it.isWhitespace() || it in "#:.-" }
        return REFERENCE_LABEL.containsMatchIn(before)
    }

    private fun matchCarrier(value: String, carriers: List<Carrier>): String? {
        val v = value.trim().lowercase()
        if (v in NO_ANSWER) return null
        return (
            carriers.firstOrNull { it.code.lowercase() == v }
                ?: carriers.firstOrNull { c -> (listOf(c.name) + c.otherNames).any { it.lowercase() == v } }
            )?.code
    }

    fun shortening(kind: ShortKind, text: String): String = buildString {
        when (kind) {
            ShortKind.NAME -> {
                appendLine("Shorten this shop product title to the brand and what the item is, in at most $MAX_NAME_WORDS words.")
                appendLine("Drop sizes, colours, flavours, scents, quantities, model numbers and selling points.")
                appendLine("Use only words from the title. Reply with only the shortened title.")
                appendLine()
                appendLine("Example: Finish Dishwasher Cleaner, Lemon, For a Deep Clean -> Finish Dishwasher Cleaner")
                appendLine()
                append("Title: $text")
            }
            ShortKind.UPDATE -> {
                appendLine("Shorten this parcel tracking update to at most $MAX_UPDATE_WORDS words, keeping its meaning.")
                appendLine("Keep any place name. Use only words from the update. Reply with only the shortened update.")
                appendLine()
                appendLine("Example: Your parcel is at the delivery depot and we'll let you know when it's out for delivery -> Parcel is at the delivery depot")
                appendLine()
                append("Update: $text")
            }
        }
    }

    /**
     * The model's shorter text, checked: one line, really shorter, within the word limit, and made
     * only of words from [source] (plus a few small ones, and singular or plural forms of its words),
     * so it can't invent a status or a place. If an update says something didn't happen ("not",
     * "failed", "missed"), the answer must too; a plain negation may be reworded ("unable" → "not").
     * Product names skip that rule: "No Oil" in a title isn't news to keep. Null when it fails any check.
     */
    fun parseShortening(kind: ShortKind, answer: String, source: String): String? {
        val line = stripFences(answer).lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        var short = line.substringAfter("->").trim()
        for (prefix in listOf("Title:", "Update:", "Shortened:", "Answer:")) {
            if (short.startsWith(prefix, ignoreCase = true)) short = short.substring(prefix.length)
        }
        short = short.replace("**", "").squashSpaces().trim().trim('"', '\'', '`', '.', ',', ';', ':', '-', ' ')
        if (short.isEmpty() || short.lowercase() in NO_ANSWER) return null
        val maxWords = if (kind == ShortKind.NAME) MAX_NAME_WORDS else MAX_UPDATE_WORDS
        if (short.split(' ').size > maxWords + 1 || short.length > MAX_SHORT_CHARS) return null
        if (short.length >= source.trim().length) return null

        val sourceWords = words(source)
        val shortWords = words(short)
        val negative = kind == ShortKind.UPDATE && sourceWords.any { it in NEGATIONS }
        fun allowed(w: String) = w in SMALL_WORDS || inWords(w, sourceWords) || (negative && w in PLAIN_NEGATIONS)
        if (shortWords.isEmpty() || !shortWords.all(::allowed)) return null
        if (negative && shortWords.none { it in NEGATIONS }) return null
        return short.replaceFirstChar { it.uppercaseChar() }
    }

    /** [w] is one of [words], or its singular or plural ("parcels" for "parcel" and back). */
    private fun inWords(w: String, words: Set<String>): Boolean =
        w in words || "${w}s" in words || (w.length > 3 && w.endsWith('s') && w.dropLast(1) in words)

    /**
     * Lower-case words, split at anything but letters and digits. A possessive or "is" ending is
     * dropped first ("parcel's" → "parcel"), then other apostrophes ("we'll" → "well").
     */
    private fun words(s: String): Set<String> = orderedWords(s).toSet()

    /** [words] in the order they appear, repeats kept. */
    private fun orderedWords(s: String): List<String> =
        s.lowercase().replace(POSSESSIVE, "").replace("'", "").replace("’", "").split(NON_WORD).filter { it.isNotEmpty() }

    /** Longest digest the widget's footer line holds. */
    internal const val MAX_DIGEST = 60

    /**
     * Words a digest may use about a delivery with this status, besides its name and when it's due.
     * "Waiting" and "collect" only for a pickup, "arrives" only for one on its way, "failed" only for
     * a failed attempt, and so on, so a digest can't move a parcel to another status.
     */
    private fun statusWords(status: DeliveryStatus): Set<String> = when (status) {
        DeliveryStatus.OUT_FOR_DELIVERY -> setOf("out", "for", "delivery", "arrives", "arrive", "arriving", "coming", "due")
        DeliveryStatus.IN_TRANSIT -> setOf("in", "transit", "on", "its", "way", "arrives", "arrive", "arriving", "coming", "due")
        DeliveryStatus.READY_FOR_PICKUP -> setOf("ready", "for", "pickup", "pick", "up", "collect", "collection", "waiting", "to")
        DeliveryStatus.INFO_RECEIVED -> setOf("label", "created", "awaiting", "dispatch", "due")
        DeliveryStatus.FAILED_ATTEMPT -> setOf("delivery", "attempt", "attempted", "failed", "missed")
        DeliveryStatus.EXCEPTION -> setOf("needs", "attention", "problem")
        DeliveryStatus.FROZEN -> setOf("no", "recent", "updates", "update")
        DeliveryStatus.NOT_FOUND -> setOf("not", "found", "waiting", "for", "carrier", "info")
        DeliveryStatus.DELIVERED -> setOf("delivered")
    }

    /** Joining words a digest may use anywhere: none of them says anything about a delivery. */
    private val DIGEST_GLUE = setOf(
        "and", "the", "a", "an", "your", "is", "are", "at", "by", "until", "both", "also", "still", "now", "expected",
        "to", "for", "of", "on", "in", "with",
    )

    /** Day and month names a digest may abbreviate ("Thursday" → "Thu"). */
    private val CALENDAR_WORDS = setOf(
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "january", "february", "march", "april", "june", "july", "august", "september", "october", "november", "december",
    )

    /** The words of [s], plus the usual three-letter forms of any day or month names in it. */
    private fun wordsWithAbbreviations(s: String): Set<String> {
        val w = words(s)
        return w + w.filter { it in CALENDAR_WORDS }.map { it.take(3) }
    }

    /** The facts as lines for the prompt: "- Shoes: out for delivery, expected today". */
    private fun factLines(facts: List<DigestFact>): String = facts.joinToString("\n") { f ->
        "- ${f.name}: ${f.status.label.lowercase()}" + (f.whenSpoken?.let { ", $it" } ?: "")
    }

    fun digest(facts: List<DigestFact>): String = buildString {
        appendLine("Sum up these parcel deliveries in one short line of at most $MAX_DIGEST characters, for a phone's home screen.")
        appendLine("Most urgent first. Use only the facts below: no other names, places, numbers or times.")
        appendLine("You may shorten an item's name to a word or two of it. Separate items with a semicolon.")
        appendLine("Reply with only the line.")
        appendLine()
        appendLine("Example:")
        appendLine("- Running shoes: out for delivery, expected today")
        appendLine("- Coffee grinder: ready for pickup, expected by Thursday")
        appendLine("Shoes arrive today; coffee grinder ready for pickup by Thursday")
        appendLine()
        appendLine("Deliveries:")
        append(factLines(facts))
    }

    /**
     * Words that say something about a delivery (a status, a day, a number), even when they're also
     * part of its name: "ready" in "Ready Meal" names the meal only where the name is written in order.
     */
    private val FACT_VOCABULARY: Set<String> by lazy {
        DeliveryStatus.entries.flatMap { statusWords(it) + words(it.label) }.toSet() +
            setOf("today", "tomorrow", "yesterday", "due") + CALENDAR_WORDS + CALENDAR_WORDS.map { it.take(3) }
    }

    private fun isFactWord(w: String) = w !in DIGEST_GLUE && (w in FACT_VOCABULARY || w.any(Char::isDigit))

    /**
     * Positions in [tokens] that name the delivery whose names are [names]: two or more of its name's
     * words in their order ("ready meal"), or one of its distinctive words that isn't a fact word
     * ("meal", "shoes"). Plural and singular match.
     */
    private fun namePositions(tokens: List<String>, names: List<List<String>>): Set<Int> {
        val found = HashSet<Int>()
        fun same(a: String, b: String) = inWords(a, setOf(b))
        for (name in names) {
            for (start in tokens.indices) for (from in name.indices) {
                var k = 0
                while (start + k < tokens.size && from + k < name.size && same(tokens[start + k], name[from + k])) k++
                val span = start until start + k
                if (k >= 2 && span.any { tokens[it] !in DIGEST_GLUE && tokens[it] !in SMALL_WORDS }) found += span
            }
        }
        val distinctive = names.flatten().filter { it.length >= 2 && it !in DIGEST_GLUE && it !in SMALL_WORDS && !isFactWord(it) }.toSet()
        tokens.forEachIndexed { i, w -> if (!isFactWord(w) && inWords(w, distinctive)) found += i }
        return found
    }

    /**
     * The model's digest, checked strictly: one line of at most [MAX_DIGEST] characters, in clauses
     * split at ";", "," or ".". Each clause must name at least one delivery (see [namePositions]),
     * and every other word must be a joining word or a fact about **each** delivery that clause names
     * (its status words or when it's due). A name's own words don't count as facts ("Meal ready" for
     * an in-transit "Ready Meal" fails). So the digest can't invent a place or a number, or give one
     * parcel another's status or day. Null when it fails any check.
     */
    fun parseDigest(answer: String, facts: List<DigestFact>): String? {
        if (facts.isEmpty()) return null
        var line = stripFences(answer).lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        line = line.removePrefix("- ").removePrefix("* ").removePrefix("• ")
        if (line.startsWith("Summary:", ignoreCase = true)) line = line.substring("Summary:".length)
        line = line.replace("**", "").squashSpaces().trim().trim('"', '\'', '`', ' ').trimEnd('.', ' ')
        if (line.length < 5 || line.length > MAX_DIGEST || line.lowercase() in NO_ANSWER) return null

        val names = facts.map { f -> listOf(orderedWords(f.name), orderedWords(f.fullName)) }
        val factWords = facts.map { f -> statusWords(f.status) + wordsWithAbbreviations(f.whenSpoken.orEmpty()) + words(f.status.label) }
        val clauses = line.split(';', ',', '.', '·').map { it.trim() }.filter { it.isNotEmpty() }
        if (clauses.isEmpty()) return null
        for (clause in clauses) {
            val tokens = orderedWords(clause)
            val positions = facts.indices.associateWith { namePositions(tokens, names[it]) }
            val named = positions.filterValues { it.isNotEmpty() }.keys
            if (named.isEmpty()) return null
            val nameOnly = named.flatMap { positions.getValue(it) }.toSet()
            for ((i, w) in tokens.withIndex()) {
                if (w in DIGEST_GLUE || i in nameOnly) continue
                if (named.all { inWords(w, factWords[it]) }) continue
                return null
            }
        }
        return line.replaceFirstChar { it.uppercaseChar() }
    }

    fun placeInUpdate(text: String): String = buildString {
        appendLine("A parcel carrier's tracking update reads: \"$text\"")
        appendLine("Which town or city does it say the parcel is at, or has just left?")
        appendLine("Use only a town or city written in the update. Ignore people's names, carrier and company names, street addresses and where the parcel is going.")
        appendLine("Reply with only \"City, Country\" on one line, or NONE if the update names no such town or city.")
    }.trimEnd()

    /**
     * One "City, Country" line whose city is written in [text] (so the model can't make one up);
     * null for NONE, no answer, or anything else.
     */
    fun parsePlaceInUpdate(answer: String, text: String): String? {
        val line = stripFences(answer).lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val place = line
            .removePrefix("Answer:").removePrefix("answer:")
            .trim().trim('"', '\'', '`', '.', ' ')
            .squashSpaces()
        if (place.lowercase() in NO_ANSWER || place.contains("unknown", ignoreCase = true)) return null
        if (place.length !in 2..MAX_PLACE || place.none(Char::isLetter)) return null
        if (place.any { it in "{}[]<>|" }) return null
        val city = compact(place.substringBefore(','))
        if (city.length < 3 || city !in compact(text)) return null
        return place
    }

    fun hubLocation(raw: String, adjacent: List<String>): String = buildString {
        appendLine("A parcel carrier logged this scan location: \"${raw.take(MAX_PLACE)}\".")
        val nearby = adjacent.filter { it.isNotBlank() && it != raw }.take(4)
        if (nearby.isNotEmpty()) appendLine("Scans before and after it were at: ${nearby.joinToString("; ") { it.take(MAX_PLACE) }}.")
        appendLine("Which town or city is it in? Ignore depot codes and words like hub, depot or delivery office.")
        appendLine("Reply with only \"City, Country\" on one line, or UNKNOWN if you can't tell.")
    }.trimEnd()

    /**
     * One "City, Country" line; null for no answer, anything that isn't a place, or an echo of the
     * input, even with a country added ("KOELNBONN, Germany"): the geocoder already failed on that name.
     */
    fun parseHubLocation(answer: String, raw: String): String? {
        val line = stripFences(answer).lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val place = line
            .removePrefix("Answer:").removePrefix("answer:")
            .trim().trim('"', '\'', '`', '.', ' ')
            .squashSpaces()
        if (place.lowercase() in NO_ANSWER || place.contains("unknown", ignoreCase = true)) return null
        if (place.length !in 2..MAX_PLACE || place.none(Char::isLetter)) return null
        if (place.any { it in "{}[]<>|" }) return null
        if (compact(place.substringBefore(',')) == compact(raw)) return null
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
