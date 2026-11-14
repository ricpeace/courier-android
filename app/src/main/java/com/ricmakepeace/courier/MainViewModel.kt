package com.ricmakepeace.courier

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ricmakepeace.courier.data.AiDownload
import com.ricmakepeace.courier.data.AiPrompts
import com.ricmakepeace.courier.data.AiReply
import com.ricmakepeace.courier.data.ApiException
import com.ricmakepeace.courier.data.Carrier
import com.ricmakepeace.courier.data.CarrierDetector
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.Digest
import com.ricmakepeace.courier.data.DigestCache
import com.ricmakepeace.courier.data.ExtractedDelivery
import com.ricmakepeace.courier.data.NewDelivery
import com.ricmakepeace.courier.data.NotificationSettings
import com.ricmakepeace.courier.data.OnDeviceAi
import com.ricmakepeace.courier.data.RefreshResult
import com.ricmakepeace.courier.data.RefreshSettings
import com.ricmakepeace.courier.data.SavedDigest
import com.ricmakepeace.courier.data.ShortTexts
import com.ricmakepeace.courier.data.TrackingMatch
import com.ricmakepeace.courier.data.valueOrNull
import com.ricmakepeace.courier.data.worthAskingOnResume
import com.ricmakepeace.courier.widget.CourierWidgets
import com.ricmakepeace.courier.work.Notifier
import com.ricmakepeace.courier.work.RefreshWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.LocalDate

/** Bytes downloaded so far and in all ([totalBytes] is 0 when AICore doesn't say). */
data class AiDownloadProgress(val bytesDownloaded: Long = 0, val totalBytes: Long = 0)

data class UiState(
    val hasKey: Boolean = false,
    val deliveries: List<Delivery> = emptyList(),
    /** False until the saved copy has been read, so the empty state doesn't flash on launch. */
    val cacheLoaded: Boolean = false,
    val carriers: List<Carrier> = emptyList(),
    val carriersLoaded: Boolean = false,
    val refreshing: Boolean = false,
    val adding: Boolean = false,
    val lastUpdated: Long = 0,
    val notificationsEnabled: Boolean = true,
    val refreshSettings: RefreshSettings = RefreshSettings(),
    val notificationSettings: NotificationSettings = NotificationSettings(),
    val mutedDeliveries: Set<String> = emptySet(),
    /** When the next background check is planned (0 = none). */
    val nextCheckAt: Long = 0,
    /** Debug builds only: made-up deliveries from files/demo.json, shown but never saved or notified. */
    val demoDeliveries: List<Delivery> = emptyList(),
    /** Parcel reads spent in the last hour (limit [DeliveryRepository.READ_LIMIT]). */
    val readsUsedThisHour: Int = 0,
    /** New deliveries still allowed in the last 24 hours. */
    val addsLeftToday: Int = DeliveryRepository.ADD_LIMIT,
    /** The user's Settings switch for on-device AI (off by default). */
    val aiEnabled: Boolean = false,
    /** Switched on, and AICore has confirmed Gemini Nano is ready. Only then is any AI-only UI shown. */
    val aiAvailable: Boolean = false,
    /** Switched on and still asking AICore. */
    val aiChecking: Boolean = false,
    /** Why the AI isn't ready, when switched on but unavailable (shown in Settings). */
    val aiProblem: String? = null,
    /** The phone can download Gemini Nano: Settings offers a button (the app never downloads unasked). */
    val aiDownloadable: Boolean = false,
    /** The download the user started, while it runs; null otherwise. */
    val aiDownload: AiDownloadProgress? = null,
    /**
     * Shorter versions of long delivery names and updates (original → short), for where the full
     * text won't fit. Empty while the on-device AI is switched off.
     */
    val shortTexts: Map<String, String> = emptyMap(),
) {
    /** What the screens show: any demo deliveries, then Parcel's. Worked out once per state. */
    val visibleDeliveries: List<Delivery> = if (demoDeliveries.isEmpty()) deliveries else demoDeliveries + deliveries
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = DeliveryRepository.get(app)

    private val _state = MutableStateFlow(
        UiState(
            hasKey = repo.apiKey != null,
            lastUpdated = repo.lastUpdated,
            notificationsEnabled = repo.notificationsEnabled,
            refreshSettings = repo.refreshSettings,
            notificationSettings = repo.notificationSettings,
            mutedDeliveries = repo.mutedDeliveries,
            readsUsedThisHour = repo.readsUsedThisHour(),
            addsLeftToday = repo.addsLeftToday(),
            aiEnabled = repo.onDeviceAiEnabled,
        ),
    )
    val state = _state.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _openRequest = MutableStateFlow<String?>(null)
    val openRequest = _openRequest.asStateFlow()

    /** A tracking number shared from another app, waiting for the Add screen to take it. */
    private val _addPrefill = MutableStateFlow<TrackingMatch?>(null)
    val addPrefill = _addPrefill.asStateFlow()

    private val ai = OnDeviceAi.get(repo)

    /** Extra details the on-device AI found in shared or copied text, for the Add screen to fill in gently. */
    private val _aiSuggestion = MutableStateFlow<ExtractedDelivery?>(null)
    val aiSuggestion = _aiSuggestion.asStateFlow()
    private var aiJob: Job? = null

    private val shortTexts = ShortTexts(File(app.filesDir, ShortTexts.FILE_NAME), ai::shorten)

    /** The widget's AI summary line, written here (the widget only reads it). */
    private val digests = DigestCache(File(app.filesDir, DigestCache.FILE_NAME))

    /** Counts the app coming to the foreground: the AI only answers then, so its work is retried. */
    private val resumes = MutableStateFlow(0)


    init {
        viewModelScope.launch {
            val cached = repo.cachedDeliveries()
            _state.update {
                // A refresh may already have landed; never replace fresh data with the saved copy.
                if (it.cacheLoaded) it else it.copy(deliveries = cached.orEmpty(), cacheLoaded = true)
            }
        }
        loadDemoDeliveries()
        loadCarriers(force = false)
        syncBackgroundWork()
        checkAi()
        watchAi()
        // The widget may be showing a picture from before an app update; and on Android 15+ the
        // widget picker gets its preview from the app, published once while the app is open.
        updateWidget()
        viewModelScope.launch { CourierWidgets.publishPreviewIfNeeded(app) }
    }

    /**
     * The on-device AI's work, all done here while the app is open (AICore refuses apps in the
     * background, and the widget never asks it):
     * - keeps [UiState.shortTexts] up to date: shows what's already known as soon as the AI is
     *   switched on, and once it's ready asks it about long names and updates it hasn't seen;
     * - then writes the widget's digest for the deliveries on the way, if the saved one was for
     *   another set (see [Digest]).
     * A new list, the AI switching off or the app coming back to the foreground cancels a run in
     * progress and starts again; finished answers are kept, so a rerun only asks about what's new.
     */
    private fun watchAi() {
        viewModelScope.launch {
            val work = _state
                .map { s -> Triple(s.aiEnabled, s.aiAvailable, if (s.aiAvailable) s.visibleDeliveries else emptyList()) }
                .distinctUntilChanged()
            combine(work, resumes) { w, _ -> w }
                .collectLatest { (enabled, available, deliveries) ->
                    if (!enabled) {
                        _state.update { it.copy(shortTexts = emptyMap()) }
                        return@collectLatest
                    }
                    val known = shortTexts.known()
                    _state.update { it.copy(shortTexts = known) }
                    if (!available) return@collectLatest
                    // Each saved answer reaches the widget at once (updates are conflated), even if
                    // this run is cancelled before it finishes.
                    shortTexts.fill(ShortTexts.wanted(deliveries)) { all ->
                        _state.update { it.copy(shortTexts = all) }
                        updateWidget()
                    }
                    if (fillDigest(deliveries)) updateWidget()
                }
        }
    }

    /** Asks the AI for a digest of [deliveries] unless the saved one is for them already. True when a new one was saved. */
    private suspend fun fillDigest(deliveries: List<Delivery>): Boolean {
        val today = LocalDate.now()
        if (Digest.activeInOrder(deliveries, today).size < Digest.MIN_DELIVERIES) return false
        val known = shortTexts.known()
        val fingerprint = Digest.fingerprint(deliveries, today, known)
        if (digests.read()?.fingerprint == fingerprint) return false
        // Empty = the answer failed the checks: kept, so the same deliveries aren't asked about again.
        val text = ai.digest(Digest.facts(deliveries, known, today)) ?: return false
        digests.save(SavedDigest(fingerprint, text))
        return text.isNotEmpty()
    }

    /** The app came to the foreground (ON_RESUME). */
    fun onResumed() {
        resumes.update { it + 1 }
        // Picks up a change of font size (which sets how many rows fit) when the app is next opened.
        updateWidget()
        // A check made while the app wasn't in front can't have got a yes: ask again now it is.
        val s = _state.value
        if (s.aiEnabled && !s.aiAvailable && !s.aiChecking && s.aiDownload == null) checkAi()
    }

    /**
     * Redraws the home-screen widget from the saved data, soon. Requests are conflated app-wide
     * (see [CourierWidgets.requestUpdate]), so a burst becomes one or two redraws and one that's
     * pending isn't lost when this view model is cleared.
     */
    private fun updateWidget() {
        CourierWidgets.requestUpdate(getApplication())
    }

    private var refreshJob: Job? = null
    private var refreshGeneration = 0

    /** [userInitiated] = pull to refresh: shows the spinner, skips the 5-minute minimum and reports errors. */
    fun refresh(userInitiated: Boolean) {
        // A delivery may have been muted from a notification while the app was closed,
        // and old reads and adds drop out of the quota windows as time passes.
        _state.update { it.copy(mutedDeliveries = repo.mutedDeliveries) }
        syncQuotaState()
        if (!_state.value.hasKey) return
        val running = refreshJob?.takeIf { it.isActive }
        if (running != null && !userInitiated) return
        if (userInitiated) _state.update { it.copy(refreshing = true) }
        val generation = ++refreshGeneration
        val updatedBefore = repo.lastUpdated
        refreshJob = viewModelScope.launch {
            try {
                // A pull during an automatic refresh waits for it rather than spending a second read.
                running?.join()
                if (running == null || repo.lastUpdated == updatedBefore) {
                    repo.refresh(force = userInitiated)?.let(::showResult)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (userInitiated || !e.rateLimited) _messages.send(e.message ?: "Couldn't refresh.")
            } catch (e: Exception) {
                if (userInitiated) _messages.send("Couldn't refresh. Try again in a moment.")
            } finally {
                // Only the latest request turns the spinner off.
                if (generation == refreshGeneration) _state.update { it.copy(refreshing = false) }
                syncQuotaState()
            }
        }
    }

    private fun showResult(result: RefreshResult) {
        _state.update { it.copy(deliveries = result.current, cacheLoaded = true, lastUpdated = repo.lastUpdated) }
        syncBackgroundWork() // fresh data can change the smart-mode plan
        syncLiveUpdates() // e.g. remove the live card once you've seen it's delivered
        updateWidget()
    }

    private fun syncLiveUpdates() {
        val ctx = getApplication<Application>()
        viewModelScope.launch { Notifier.syncLiveUpdates(ctx, _state.value.deliveries) }
    }

    fun setNotificationSettings(settings: NotificationSettings) {
        repo.notificationSettings = settings
        _state.update { it.copy(notificationSettings = settings) }
        syncBackgroundWork() // quiet hours move the next check
        syncLiveUpdates()
    }

    fun setMuted(id: String, muted: Boolean) {
        repo.setMuted(id, muted)
        _state.update { it.copy(mutedDeliveries = repo.mutedDeliveries) }
        if (muted) Notifier.cancelFor(getApplication(), id)
        syncLiveUpdates()
    }

    fun loadCarriers(force: Boolean) {
        viewModelScope.launch {
            val carriers = repo.carriers(forceReload = force)
            _state.update { it.copy(carriers = carriers, carriersLoaded = true) }
        }
    }

    fun saveApiKey(key: String) {
        viewModelScope.launch {
            refreshJob?.cancelAndJoin() // a refresh with the old key must not land afterwards
            val changed = repo.replaceApiKey(key)
            _state.update {
                if (changed) it.copy(hasKey = repo.apiKey != null, deliveries = emptyList(), cacheLoaded = true, lastUpdated = 0)
                else it.copy(hasKey = repo.apiKey != null)
            }
            updateWidget()
            syncBackgroundWork()
            refresh(userInitiated = true)
        }
    }

    fun signOut() {
        viewModelScope.launch {
            refreshJob?.cancelAndJoin()
            repo.signOut()
            Notifier.cancelAll(getApplication())
            _state.update { it.copy(hasKey = false, deliveries = emptyList(), lastUpdated = 0) }
            updateWidget() // "Connect Courier to Parcel"
            syncBackgroundWork()
        }
    }

    fun setNotifications(enabled: Boolean) {
        repo.notificationsEnabled = enabled
        _state.update { it.copy(notificationsEnabled = enabled) }
        syncBackgroundWork()
        syncLiveUpdates()
    }

    fun setRefreshSettings(settings: RefreshSettings) {
        repo.refreshSettings = settings
        _state.update { it.copy(refreshSettings = settings) }
        syncBackgroundWork()
    }

    fun addDelivery(delivery: NewDelivery, onSuccess: () -> Unit) {
        if (_state.value.adding) return
        viewModelScope.launch {
            _state.update { it.copy(adding = true) }
            try {
                repo.addDelivery(delivery)
                onSuccess()
                _messages.send("Added. Tracking details appear once Parcel checks the carrier.")
                // Pick up the new entry if the hourly budget allows; stay quiet if not.
                try {
                    repo.refresh(force = true)?.let(::showResult)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The delivery is added; the list catches up at the next refresh.
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _messages.send(e.message ?: "Couldn't add the delivery.")
            } catch (e: Exception) {
                _messages.send("Couldn't add the delivery. Try again in a moment.")
            } finally {
                _state.update { it.copy(adding = false) }
                syncQuotaState()
            }
        }
    }

    fun showMessage(text: String) {
        viewModelScope.launch { _messages.send(text) }
    }

    fun openDelivery(id: String) {
        _openRequest.value = id
    }

    /** Opens the Add delivery screen, empty (the widget's add button). */
    fun openAdd() {
        _addPrefill.value = TrackingMatch("", null)
    }

    fun consumeOpenRequest() {
        _openRequest.value = null
    }

    /**
     * Text shared to Courier (e.g. a dispatch email): opens Add with the tracking number in it.
     * The format rules fill it in straight away; the on-device AI, if on, may add more later.
     */
    fun onSharedText(text: String) {
        val match = CarrierDetector.extractFromText(text, _state.value.carriers)
        _addPrefill.value = match ?: TrackingMatch("", null)
        val noNumber = "Couldn't find a tracking number in that. Type or paste it in."
        // If the AI might still find one, say so only once it has had its go.
        val asking = enhanceFromText(text, messageIfNoNumber = if (match == null) noNumber else null)
        if (match == null && !asking) showMessage(noNumber)
    }

    /**
     * Asks the on-device AI for the details in a dispatch message, after the format rules have
     * already filled in what they found. Returns false (and does nothing) when the AI is off or the
     * text is just a number. Whatever the AI finds arrives in [aiSuggestion]; a failure is silent.
     */
    fun enhanceFromText(text: String, messageIfNoNumber: String? = null): Boolean {
        if (!repo.onDeviceAiEnabled || !AiPrompts.looksLikeMessage(text)) return false
        aiJob?.cancel()
        _aiSuggestion.value = null
        aiJob = viewModelScope.launch {
            val resumesBefore = resumes.value
            var reply = ai.extractDeliveryDetailsReply(text, _state.value.carriers)
            // Asked before the app was in front (e.g. a share that started Courier): ask again once it
            // has come to the foreground, for up to SHARE_RESUME_WAIT_MS. AICore busy or out of quota
            // while the app is open isn't helped by waiting, so that falls straight through.
            if (reply.worthAskingOnResume(ai.isInForegroundNow())) {
                val resumed = withTimeoutOrNull(SHARE_RESUME_WAIT_MS) { resumes.first { it > resumesBefore } }
                if (resumed != null) reply = ai.extractDeliveryDetailsReply(text, _state.value.carriers)
            }
            val found = reply.valueOrNull
            if (found != null) _aiSuggestion.value = found
            if (found?.trackingNumber == null && messageIfNoNumber != null) _messages.send(messageIfNoNumber)
        }
        return true
    }

    fun clearAiSuggestion() {
        aiJob?.cancel()
        _aiSuggestion.value = null
    }

    fun setOnDeviceAi(enabled: Boolean) {
        repo.onDeviceAiEnabled = enabled
        _state.update { it.copy(aiEnabled = enabled) }
        updateWidget() // short names and the digest show only while it's on
        if (!enabled) {
            clearAiSuggestion()
            downloadJob?.cancel()
        }
        // Switching it on is the user's retry: forget earlier failures and ask AICore afresh.
        checkAi(fresh = enabled)
    }

    private var downloadJob: Job? = null

    /** The user tapped "Download Gemini Nano" in Settings: the only way the model is ever downloaded. */
    fun downloadAiModel() {
        if (downloadJob?.isActive == true || !repo.onDeviceAiEnabled) return
        _state.update { it.copy(aiDownload = AiDownloadProgress()) }
        downloadJob = viewModelScope.launch {
            var failure: String? = null
            try {
                ai.download().collect { step ->
                    when (step) {
                        is AiDownload.Started -> _state.update { it.copy(aiDownload = AiDownloadProgress(0, step.totalBytes)) }
                        is AiDownload.Progress -> _state.update {
                            it.copy(aiDownload = (it.aiDownload ?: AiDownloadProgress()).copy(bytesDownloaded = step.bytesDownloaded))
                        }
                        AiDownload.Done -> Unit
                        is AiDownload.Failed -> failure = step.reason
                    }
                }
            } finally {
                _state.update { it.copy(aiDownload = null) }
            }
            failure?.let { _messages.send("Couldn't download Gemini Nano: $it") }
            checkAi(fresh = true)
        }
    }

    /** Asks AICore (only when switched on) whether Gemini Nano is ready, for [UiState.aiAvailable]. */
    private fun checkAi(fresh: Boolean = false) {
        if (!repo.onDeviceAiEnabled) {
            _state.update { it.copy(aiAvailable = false, aiChecking = false, aiProblem = null, aiDownloadable = false, aiDownload = null) }
            return
        }
        _state.update { it.copy(aiChecking = true) }
        viewModelScope.launch {
            if (fresh) ai.reset()
            val ready = ai.isAvailable()
            _state.update {
                it.copy(
                    aiAvailable = ready && repo.onDeviceAiEnabled,
                    aiChecking = false,
                    aiProblem = if (ready) null else ai.problem,
                    aiDownloadable = !ready && ai.isDownloadable,
                )
            }
        }
    }

    fun consumeAddPrefill() {
        _addPrefill.value = null
    }

    /** Debug builds only (see src/debug DemoDeliveries): made-up deliveries for trying the screens. */
    private fun loadDemoDeliveries() {
        viewModelScope.launch {
            val demo = DemoDeliveries.load(getApplication())
            if (demo.isNotEmpty()) _state.update { it.copy(demoDeliveries = demo) }
        }
    }

    /** Copies the repository's quota counters into [state], so Settings and Add redraw when they change. */
    private fun syncQuotaState() {
        _state.update { it.copy(readsUsedThisHour = repo.readsUsedThisHour(), addsLeftToday = repo.addsLeftToday()) }
    }

    private fun syncBackgroundWork() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            if (repo.apiKey != null && repo.notificationsEnabled) RefreshWorker.schedule(ctx)
            else RefreshWorker.cancel(ctx)
            _state.update { it.copy(nextCheckAt = repo.nextCheckAt) }
        }
    }

    private companion object {
        /** How long a share refused because the app wasn't in front waits for it to come to the front. */
        const val SHARE_RESUME_WAIT_MS = 10_000L
    }
}
