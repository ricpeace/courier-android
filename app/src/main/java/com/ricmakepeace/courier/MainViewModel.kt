package com.ricmakepeace.courier

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ricmakepeace.courier.data.AiDownload
import com.ricmakepeace.courier.data.AiPrompts
import com.ricmakepeace.courier.data.AiReply
import com.ricmakepeace.courier.data.ApiException
import com.ricmakepeace.courier.data.AppShortcut
import com.ricmakepeace.courier.data.BarcodeKind
import com.ricmakepeace.courier.data.BarcodeParser
import com.ricmakepeace.courier.data.ScanEvent
import com.ricmakepeace.courier.data.ScanPhase
import com.ricmakepeace.courier.data.Carrier
import com.ricmakepeace.courier.data.CarrierDetector
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.Digest
import com.ricmakepeace.courier.data.DigestCache
import com.ricmakepeace.courier.data.ExtractedDelivery
import com.ricmakepeace.courier.data.NewDelivery
import com.ricmakepeace.courier.data.NotificationSettings
import com.ricmakepeace.courier.data.GitHubReleases
import com.ricmakepeace.courier.data.OnDeviceAi
import com.ricmakepeace.courier.data.ReleaseSource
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
import kotlinx.coroutines.CoroutineStart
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
    /** Parcel has refused the saved key (see [DeliveryRepository.keyRejected]); Settings says so. */
    val keyRejected: Boolean = false,
    val deliveries: List<Delivery> = emptyList(),
    /** False until the saved copy has been read, so the empty state doesn't flash on launch. */
    val cacheLoaded: Boolean = false,
    val carriers: List<Carrier> = emptyList(),
    val carriersLoaded: Boolean = false,
    val refreshing: Boolean = false,
    val adding: Boolean = false,
    val lastUpdated: Long = 0,
    val notificationsEnabled: Boolean = true,
    /** A Courier widget is on a home screen, so background checks run even with notifications off. */
    val widgetPlaced: Boolean = false,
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
    /** Whether this device can run Gemini Nano at all; null until known. False greys out the switch. */
    val aiSupported: Boolean? = null,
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
    /** Where a barcode scan from the Add screen has got to (see [ScanPhase]). */
    val scanner: ScanPhase = ScanPhase.Idle,
    /** A newer Courier is out (its version, "1.2"): Settings links to it. */
    val updateAvailable: String? = null,
    /** The same, until the user says "Not now": the list has a card about it. */
    val updateToAnnounce: String? = null,
) {
    /** What the screens show: any demo deliveries, then Parcel's. Worked out once per state. */
    val visibleDeliveries: List<Delivery> = if (demoDeliveries.isEmpty()) deliveries else demoDeliveries + deliveries
}

class MainViewModel
/** For tests: a repository on a fake Parcel, and an AI that never reaches ML Kit. */
internal constructor(
    app: Application,
    private val repo: DeliveryRepository,
    private val ai: OnDeviceAi,
    releases: ReleaseSource = GitHubReleases,
    /** Whether a Courier widget is on a home screen; asked again whenever checks are re-planned. */
    private val widgetPlaced: (Context) -> Boolean = CourierWidgets::anyPlaced,
) : AndroidViewModel(app) {

    /** The app's own: the shared repository and AI (the system's view model factory calls this). */
    constructor(app: Application) : this(app, DeliveryRepository.get(app), OnDeviceAi.get(DeliveryRepository.get(app)))

    private val updates = repo.updateCheck(BuildConfig.VERSION_NAME, releases)
    private var updateJob: Job? = null

    private val _state = MutableStateFlow(
        UiState(
            hasKey = keySaved,
            keyRejected = repo.keyRejected,
            lastUpdated = repo.lastUpdated,
            notificationsEnabled = repo.notificationsEnabled,
            refreshSettings = repo.refreshSettings,
            notificationSettings = repo.notificationSettings,
            mutedDeliveries = repo.mutedDeliveries,
            readsUsedThisHour = repo.readsUsedThisHour(),
            addsLeftToday = repo.addsLeftToday(),
            aiEnabled = repo.onDeviceAiEnabled,
            updateAvailable = updates.available,
            updateToAnnounce = updates.toAnnounce,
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

    /** Whether an API key is saved: what [UiState.hasKey] and the connected-only extras follow. */
    private val keySaved: Boolean get() = repo.apiKey != null

    /** Extra details the on-device AI found in shared or copied text, for the Add screen to fill in gently. */
    private val _aiSuggestion = MutableStateFlow<ExtractedDelivery?>(null)
    val aiSuggestion = _aiSuggestion.asStateFlow()
    private var aiJob: Job? = null

    private val shortTexts = ShortTexts(File(app.filesDir, ShortTexts.FILE_NAME), ai::shorten)

    /** The widget's AI summary line, written here (the widget only reads it). */
    private val digests = DigestCache(File(app.filesDir, DigestCache.FILE_NAME))

    private val barcodeScanner = BarcodeScanner(app)
    private var scanJob: Job? = null

    /** Counts the app coming to the foreground: the AI only answers then, so its work is retried. */
    private val resumes = MutableStateFlow(0)


    init {
        // The saved list at launch, then again after every refresh, including the background checks'
        // while the app is open or still in memory: opening it from their notification shows their news.
        viewModelScope.launch { repo.refreshes.collect { showSaved() } }
        loadDemoDeliveries()
        loadCarriers(force = false)
        syncBackgroundWork()
        checkAi()
        checkAiSupport()
        watchAi()
        // The widget may be showing a picture from before an app update; and on Android 15+ the
        // widget picker gets its preview from the app, published once while the app is open.
        updateWidget()
        viewModelScope.launch { CourierWidgets.publishPreviewIfNeeded(app) }
        syncConnectedExtras()
    }

    /**
     * Things that follow whether an API key is saved: the launcher shortcuts (shown only while
     * connected) and, while connected, a low-priority request for the barcode scanner module so the
     * first scan rarely has to wait for a download.
     */
    private fun syncConnectedExtras() {
        val connected = keySaved
        val app = getApplication<Application>()
        viewModelScope.launch { Shortcuts.sync(app, connected) }
        if (connected) barcodeScanner.installLater()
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
        // A widget can be added or removed while the app is in the background.
        if (widgetPlaced(getApplication()) != _state.value.widgetPlaced) syncBackgroundWork()
        // A check made while the app wasn't in front can't have got a yes: ask again now it is.
        val s = _state.value
        if (s.aiEnabled && !s.aiAvailable && !s.aiChecking && s.aiDownload == null) checkAi()
        if (s.aiSupported == null) checkAiSupport()
        if (updateJob?.isActive != true) {
            updateJob = viewModelScope.launch {
                updates.checkIfDue()
                showUpdate()
            }
        }
    }

    private fun showUpdate() =
        _state.update { it.copy(updateAvailable = updates.available, updateToAnnounce = updates.toAnnounce) }

    /** "Not now" on the list's card: quiet until the version after that one. Settings still has the link. */
    fun dismissUpdate() {
        updates.dismiss()
        showUpdate()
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
                reportingFailures(
                    block = {
                        // A pull during an automatic refresh waits for it rather than spending a second read.
                        running?.join()
                        if (running == null || repo.lastUpdated == updatedBefore) {
                            repo.refresh(force = userInitiated)?.let(::showResult)
                        }
                    },
                    message = { e ->
                        when {
                            e is ApiException -> if (userInitiated || !e.rateLimited) e.message ?: "Couldn't refresh." else null
                            userInitiated -> "Couldn't refresh. Try again in a moment."
                            else -> null
                        }
                    },
                )
            } finally {
                // Only the latest request turns the spinner off.
                if (generation == refreshGeneration) _state.update { it.copy(refreshing = false) }
                syncQuotaState()
                // A refused key switches background checks off and changes the widget.
                if (repo.keyRejected) {
                    syncBackgroundWork()
                    updateWidget()
                }
            }
        }
    }

    /** Shows the list as last saved, with its time. */
    private suspend fun showSaved() {
        while (true) {
            val updated = repo.lastUpdated
            val saved = repo.cachedDeliveries().orEmpty()
            // Signed out, a new key or a newer list while reading: what was read may be out of date.
            if (repo.lastUpdated != updated) continue
            _state.update { it.copy(deliveries = saved, cacheLoaded = true, lastUpdated = updated) }
            return
        }
    }

    private fun showResult(result: RefreshResult) {
        _state.update { it.copy(deliveries = result.current, cacheLoaded = true, lastUpdated = repo.lastUpdated) }
        Notifier.cancelKeyRejected(getApplication()) // a success clears any "key rejected" mark
        syncBackgroundWork() // fresh data can change the smart-mode plan (and resumes checks after a rejection)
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
            if (changed) Notifier.cancelKeyRejected(getApplication())
            _state.update {
                if (changed) it.copy(hasKey = keySaved, keyRejected = false, deliveries = emptyList(), cacheLoaded = true, lastUpdated = 0)
                else it.copy(hasKey = keySaved)
            }
            updateWidget()
            syncBackgroundWork()
            syncConnectedExtras()
            refresh(userInitiated = true)
        }
    }

    fun signOut() {
        viewModelScope.launch {
            refreshJob?.cancelAndJoin()
            cancelScan()
            repo.signOut()
            Notifier.cancelAll(getApplication())
            _state.update { it.copy(hasKey = false, keyRejected = false, deliveries = emptyList(), lastUpdated = 0) }
            updateWidget() // "Connect Courier to Parcel"
            syncBackgroundWork()
            syncConnectedExtras()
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
                reportingFailures(
                    block = {
                        repo.addDelivery(delivery)
                        onSuccess()
                        _messages.send("Added. Tracking details appear once Parcel checks the carrier.")
                        // Pick up the new entry if the hourly budget allows; stay quiet if not: the
                        // delivery is added, and the list catches up at the next refresh.
                        reportingFailures(block = { repo.refresh(force = true)?.let(::showResult) }, message = { null })
                    },
                    message = { e ->
                        if (e is ApiException) e.message ?: "Couldn't add the delivery."
                        else "Couldn't add the delivery. Try again in a moment."
                    },
                )
            } finally {
                _state.update { it.copy(adding = false) }
                syncQuotaState()
            }
        }
    }

    /**
     * Runs [block]; if it fails, shows the snackbar [message] gives for the failure (none for null).
     * Cancellation always passes through, so a cancelled job stops rather than reporting an error.
     */
    private suspend inline fun reportingFailures(block: () -> Unit, message: (Exception) -> String?) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message(e)?.let { _messages.send(it) }
        }
    }

    fun showMessage(text: String) {
        viewModelScope.launch { _messages.send(text) }
    }

    fun openDelivery(id: String) {
        _openRequest.value = id
    }

    /**
     * Opens the Add delivery screen, empty (the widget's add button, the launcher shortcuts); with
     * [scan], opens the barcode scanner over it straight away.
     */
    fun openAdd(scan: Boolean = false) {
        _addPrefill.value = TrackingMatch("", null)
        if (scan) scanBarcode()
    }

    /**
     * Opens Google's barcode scanner for the Add screen, downloading it first if needed
     * ([UiState.scanner] shows progress). A number found fills the tracking field through
     * [addPrefill]; cancelling leaves the screen as it was; a failure is a snackbar.
     */
    fun scanBarcode() {
        if (!_state.value.scanner.acceptsTap) return
        // A tap while "scanning" means the scanner's screen never showed: start again.
        scanJob?.cancel()
        Shortcuts.reportUsed(getApplication(), AppShortcut.SCAN)
        step(ScanEvent.Tap)
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext[Job]
            // Only this scan's reports count: not ones arriving after it was cancelled or replaced.
            fun current() = self != null && self.isActive && scanJob === self
            try {
                val result = barcodeScanner.scan(
                    onDownload = { progress -> if (current()) step(ScanEvent.Progress(progress)) },
                    onLaunch = { if (current()) step(ScanEvent.Launched) },
                )
                if (current()) step(ScanEvent.Ended)
                when (result) {
                    is BarcodeScanner.Result.Scanned -> onScanned(result.text, result.kind)
                    BarcodeScanner.Result.Ready -> _messages.send("Barcode scanner ready. Tap the scan button to scan.")
                    BarcodeScanner.Result.Cancelled -> Unit
                    is BarcodeScanner.Result.Failed -> _messages.send(result.message)
                }
            } finally {
                if (scanJob === self) {
                    scanJob = null
                    step(ScanEvent.Ended)
                }
            }
        }
        scanJob = job
        job.start()
    }

    private fun step(event: ScanEvent) {
        _state.update { it.copy(scanner = it.scanner.next(event)) }
    }

    /** The Add screen was left: stop waiting for the scanner (a download carries on in Play services). */
    fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
        step(ScanEvent.Ended)
    }

    /**
     * A scanned barcode: the tracking number in it fills the field (other fields are kept). A link
     * or message goes the way a share does, so the on-device AI, if on, can add details or find a
     * number the format rules missed. Nothing usable leaves the field alone, with a snackbar.
     */
    private fun onScanned(text: String, kind: BarcodeKind) {
        val scanned = BarcodeParser.parse(text, kind, _state.value.carriers)
        prefillAdd(scanned.match, scanned.text, noNumber = "No tracking number in that barcode", openEmpty = false)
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
        prefillAdd(match, text, noNumber = "Couldn't find a tracking number in that. Type or paste it in.", openEmpty = true)
    }

    /**
     * Fills the Add screen with [match], or with nothing when there's none and [openEmpty] (else
     * the screen is left as it is). Then lets the on-device AI, if on, read [text] for more; with no
     * number found, [noNumber] is shown, once the AI has had its go if it's asked.
     */
    private fun prefillAdd(match: TrackingMatch?, text: String?, noNumber: String, openEmpty: Boolean) {
        (match ?: TrackingMatch("", null).takeIf { openEmpty })?.let { _addPrefill.value = it }
        val asking = text != null && enhanceFromText(text, messageIfNoNumber = if (match == null) noNumber else null)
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

    private var supportJob: Job? = null

    /** Asks AICore whether this device can run Gemini Nano at all (also while switched off), for Settings. */
    private fun checkAiSupport() {
        if (supportJob?.isActive == true) return
        supportJob = viewModelScope.launch {
            val supported = ai.deviceSupport()
            _state.update { it.copy(aiSupported = supported) }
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

    /** Copies the repository's quota counters and the key's standing into [state], so Settings and Add redraw when they change. */
    private fun syncQuotaState() {
        _state.update {
            it.copy(readsUsedThisHour = repo.readsUsedThisHour(), addsLeftToday = repo.addsLeftToday(), keyRejected = repo.keyRejected)
        }
    }

    private fun syncBackgroundWork() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val placed = widgetPlaced(ctx)
            RefreshWorker.sync(ctx, placed, repo)
            _state.update { it.copy(widgetPlaced = placed, nextCheckAt = repo.nextCheckAt) }
        }
    }

    private companion object {
        /** How long a share refused because the app wasn't in front waits for it to come to the front. */
        const val SHARE_RESUME_WAIT_MS = 10_000L
    }
}
