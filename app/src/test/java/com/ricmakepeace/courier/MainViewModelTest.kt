package com.ricmakepeace.courier

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.mlkit.genai.common.FeatureStatus
import com.ricmakepeace.courier.data.AiDownload
import com.ricmakepeace.courier.data.AiEngine
import com.ricmakepeace.courier.data.ApiException
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.FakeSharedPreferences
import com.ricmakepeace.courier.data.NewDelivery
import com.ricmakepeace.courier.data.NotificationSettings
import com.ricmakepeace.courier.data.NotifyLevel
import com.ricmakepeace.courier.data.OnDeviceAi
import com.ricmakepeace.courier.data.ParcelClient
import com.ricmakepeace.courier.data.RefreshInterval
import com.ricmakepeace.courier.data.RefreshSettings
import com.ricmakepeace.courier.data.TrackingMatch
import com.ricmakepeace.courier.data.parseDeliveries
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * The view model's own decisions: what a refresh, an add or a setting does to [UiState], which
 * failures become a message, and the share, add and open requests. Parcel is a fake (no network,
 * no real key) and the on-device AI is never reached. Robolectric supplies the Android parts
 * (WorkManager, notifications, shortcuts, the widget) that the view model calls on the way.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class MainViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val minute = 60_000L
    private var now = 1_800_000_000_000L
    private val client = FakeParcel()
    private lateinit var app: Application
    private lateinit var repo: DeliveryRepository

    /** Counts requests to the on-device AI; every test expects none. */
    private val aiRuns = AtomicInteger()
    private lateinit var ai: OnDeviceAi
    private val store = ViewModelStore()
    private val scopes = mutableListOf<Job>()

    /** Stands in for GitHub's newest release, and counts the times it's asked. */
    private var latestRelease: String? = null
    private var releaseAsks = 0

    /** Stands in for a Courier widget on the home screen. */
    private var widgetPlaced = false

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        repo = DeliveryRepository(FakeSharedPreferences(), tmp.newFolder(), client) { now }
        ai = OnDeviceAi(
            enabled = { repo.onDeviceAiEnabled },
            // Only the device-support question reaches it (allowed while off): this "device" has no Gemini Nano.
            engineFactory = {
                object : AiEngine {
                    override suspend fun checkStatus() = FeatureStatus.UNAVAILABLE
                    override suspend fun generate(prompt: String): String? { aiRuns.incrementAndGet(); error("Tests never run the AI") }
                    override fun download(): Flow<AiDownload> { aiRuns.incrementAndGet(); return emptyFlow() }
                }
            },
            inForeground = { true },
            awaitForeground = { true },
        )
    }

    @After fun tearDown() {
        store.clear() // cancels viewModelScope
        // Work it had on other threads comes back through Main to finish: wait, or resetMain can clash with it.
        runBlocking { withTimeout(10_000) { scopes.joinAll() } }
        Dispatchers.resetMain()
        assertEquals("the on-device AI was never asked anything", 0, aiRuns.get())
    }

    @Test fun aNewerCourierIsAnnouncedUntilNotNow() {
        latestRelease = "v99.0"
        val vm = viewModel()
        vm.onResumed()
        vm.awaitState { it.updateToAnnounce == "99.0" }
        vm.onResumed()
        assertEquals("asked once a day", 1, releaseAsks)
        vm.dismissUpdate()
        assertNull(vm.state.value.updateToAnnounce)
        assertEquals("Settings keeps the link", "99.0", vm.state.value.updateAvailable)
    }

    /** A view model on [repo], once it has read the saved list and the carriers. */
    private fun viewModel(): MainViewModel {
        val factory = viewModelFactory { initializer { MainViewModel(app, repo, ai, { releaseAsks++; latestRelease }) { widgetPlaced } } }
        val vm = ViewModelProvider.create(store, factory)[MainViewModel::class.java]
        scopes += vm.viewModelScope.coroutineContext.job
        vm.awaitState { it.cacheLoaded && it.carriersLoaded }
        return vm
    }

    private fun MainViewModel.awaitState(predicate: (UiState) -> Boolean): UiState =
        runBlocking { withTimeout(5_000) { state.first(predicate) } }

    private fun MainViewModel.nextMessage(): String =
        runBlocking { withTimeout(5_000) { messages.first() } }

    /** Call once the work that would have sent a message is known to be done. */
    private fun MainViewModel.assertNoMessage() =
        assertNull(runBlocking { withTimeoutOrNull(100) { messages.first() } })

    private val sampleJson = javaClass.getResource("/sample_deliveries.json")!!.readText()
    private val sample = parseDeliveries(sampleJson)

    // Launch

    @Test fun launchShowsTheSavedListWithoutAskingParcel() {
        repo.apiKey = "key-1"
        runBlocking { repo.refresh(force = true) }
        val vm = viewModel()
        assertTrue(vm.state.value.hasKey)
        assertEquals(sample, vm.state.value.deliveries)
        assertEquals(1, client.fetches.get())
        assertEquals(1, vm.state.value.readsUsedThisHour)
    }

    @Test fun aNewViewModelStartsFromTheSavedSettings() {
        val refresh = RefreshSettings(RefreshInterval.HOURLY, dailyMinuteOfDay = 9 * 60, smart = true)
        val notify = NotificationSettings(level = NotifyLevel.KEY, quietHours = true)
        repo.refreshSettings = refresh
        repo.notificationSettings = notify
        repo.notificationsEnabled = false
        repo.setMuted("rm|AB1", true)
        val s = viewModel().state.value
        assertFalse(s.hasKey)
        assertEquals(refresh, s.refreshSettings)
        assertEquals(notify, s.notificationSettings)
        assertFalse(s.notificationsEnabled)
        assertEquals(setOf("rm|AB1"), s.mutedDeliveries)
        assertFalse("the on-device AI is off until switched on", s.aiEnabled)
        assertEquals(DeliveryRepository.ADD_LIMIT, s.addsLeftToday)
    }

    // Refresh

    @Test fun aBackgroundChecksNewsShowsWithoutAskingParcelAgain() {
        repo.apiKey = "key-1"
        runBlocking { repo.refresh(force = true) }
        val vm = viewModel()
        assertEquals(sample, vm.state.value.deliveries)
        now += 20 * minute
        client.json = """{"success":true,"deliveries":[]}"""
        runBlocking { repo.refresh(force = false, reserve = 6, minAgeMs = 10 * minute) } // the background check
        // The app comes to the front a minute later, from the check's notification: too soon to ask Parcel.
        now += minute
        vm.refresh(userInitiated = false)
        val s = vm.awaitState { it.deliveries.isEmpty() }
        assertEquals(repo.lastUpdated, s.lastUpdated)
        assertEquals(2, client.fetches.get())
    }

    @Test fun pullToRefreshShowsParcelsList() {
        repo.apiKey = "key-1"
        val vm = viewModel()
        vm.refresh(userInitiated = true)
        // The quota is synced last, just after the spinner goes off.
        val s = vm.awaitState { !it.refreshing && it.readsUsedThisHour == 1 }
        assertEquals(sample, s.deliveries)
        assertEquals(now, s.lastUpdated)
        assertEquals(1, client.fetches.get())
    }

    @Test fun pullToRefreshShowsTheSpinnerUntilParcelAnswers() {
        repo.apiKey = "key-1"
        val vm = viewModel()
        client.fetchGate = CompletableDeferred()
        vm.refresh(userInitiated = true)
        assertTrue(vm.state.value.refreshing)
        client.fetchGate!!.complete(Unit)
        vm.awaitState { !it.refreshing }
    }

    @Test fun refreshWithoutAKeyAsksNothing() {
        val vm = viewModel()
        vm.refresh(userInitiated = true)
        assertFalse(vm.state.value.refreshing)
        assertEquals(0, client.fetches.get())
        vm.assertNoMessage()
    }

    @Test fun failedPullToRefreshSaysWhyAndKeepsTheList() {
        repo.apiKey = "key-1"
        runBlocking { repo.refresh(force = true) }
        val vm = viewModel()
        val updated = vm.state.value.lastUpdated
        client.failFetch = ApiException("Parcel server error (500).")
        vm.refresh(userInitiated = true)
        assertEquals("Parcel server error (500).", vm.nextMessage())
        val s = vm.awaitState { !it.refreshing && it.readsUsedThisHour == 2 } // a failed read still counts
        assertEquals(sample, s.deliveries)
        assertEquals(updated, s.lastUpdated)
    }

    @Test fun pullToRefreshWithoutAConnectionGivesAPlainMessage() {
        repo.apiKey = "key-1"
        val vm = viewModel()
        client.failFetch = IOException("Unable to resolve host")
        vm.refresh(userInitiated = true)
        assertEquals("Couldn't refresh. Try again in a moment.", vm.nextMessage())
    }

    @Test fun automaticRefreshStaysQuietAboutConnectionsAndRateLimits() {
        repo.apiKey = "key-1"
        val vm = viewModel()
        client.failFetch = IOException("Unable to resolve host")
        vm.refresh(userInitiated = false)
        vm.awaitState { it.readsUsedThisHour == 1 }
        vm.assertNoMessage()

        now += 6 * minute
        client.failFetch = ApiException("Parcel's request limit has been reached.", rateLimited = true)
        vm.refresh(userInitiated = false)
        vm.awaitState { it.readsUsedThisHour == 2 }
        vm.assertNoMessage()
    }

    @Test fun automaticRefreshReportsOtherParcelErrors() {
        repo.apiKey = "key-1"
        val vm = viewModel()
        client.failFetch = ApiException("Your Parcel API key wasn't accepted.")
        vm.refresh(userInitiated = false)
        assertEquals("Your Parcel API key wasn't accepted.", vm.nextMessage())
    }

    @Test fun pullDuringTheCooldownAsksNothingAndSaysHowLongIsLeft() {
        repo.apiKey = "key-1"
        val vm = viewModel()
        client.failFetch = ApiException("Parcel's request limit has been reached.", rateLimited = true)
        vm.refresh(userInitiated = true)
        assertEquals("Parcel's request limit has been reached.", vm.nextMessage())
        vm.awaitState { !it.refreshing }
        client.failFetch = null

        now += 6 * minute
        vm.refresh(userInitiated = true)
        assertTrue(vm.nextMessage().endsWith("Try again in 9 min."))
        val s = vm.awaitState { !it.refreshing }
        assertEquals("nothing sent during the cooldown", 1, client.fetches.get())
        assertEquals(1, s.readsUsedThisHour)
        assertTrue(s.deliveries.isEmpty())
    }

    @Test fun automaticRefreshDuringTheCooldownSkipsQuietly() {
        repo.apiKey = "key-1"
        val vm = viewModel()
        client.failFetch = ApiException("Too many requests.", rateLimited = true)
        vm.refresh(userInitiated = true)
        vm.nextMessage()
        vm.awaitState { !it.refreshing }
        client.failFetch = null

        now += 6 * minute
        vm.refresh(userInitiated = false)
        // A pull straight after waits for the automatic one, so its message is the first to arrive.
        vm.refresh(userInitiated = true)
        assertTrue(vm.nextMessage().endsWith("Try again in 9 min."))
        vm.awaitState { !it.refreshing }
        assertEquals(1, client.fetches.get())
    }

    // API key

    @Test fun savingAKeyConnectsAndLoadsTheList() {
        val vm = viewModel()
        vm.saveApiKey("key-1")
        val s = vm.awaitState { it.hasKey && !it.refreshing && it.deliveries.isNotEmpty() }
        assertEquals(sample, s.deliveries)
        assertEquals("key-1", repo.apiKey)
        assertEquals("key-1", client.lastKey)
    }

    @Test fun aDifferentKeyDropsTheOldAccountsList() {
        repo.apiKey = "key-1"
        runBlocking { repo.refresh(force = true) }
        val vm = viewModel()
        assertEquals(sample, vm.state.value.deliveries)
        client.failFetch = ApiException("Your Parcel API key wasn't accepted.")
        vm.saveApiKey("key-2")
        assertEquals("Your Parcel API key wasn't accepted.", vm.nextMessage())
        val s = vm.awaitState { !it.refreshing }
        assertTrue(s.deliveries.isEmpty())
        assertEquals(0, s.lastUpdated)
        assertEquals("key-2", client.lastKey)
    }

    @Test fun signingOutForgetsTheKeyAndTheList() {
        repo.apiKey = "key-1"
        runBlocking { repo.refresh(force = true) }
        val vm = viewModel()
        vm.signOut()
        val s = vm.awaitState { !it.hasKey }
        assertTrue(s.deliveries.isEmpty())
        assertEquals(0, s.lastUpdated)
        assertNull(repo.apiKey)
        assertNull(runBlocking { repo.cachedDeliveries() })
    }

    // Adding a delivery

    @Test fun addingADeliveryReportsSuccessAndPicksUpTheList() {
        repo.apiKey = "key-1"
        val vm = viewModel()
        var succeeded = 0
        vm.addDelivery(newDelivery) { succeeded++ }
        assertEquals("Added. Tracking details appear once Parcel checks the carrier.", vm.nextMessage())
        // The list is read again straight after; the quotas are synced last, once adding is over.
        val s = vm.awaitState { !it.adding && it.addsLeftToday == DeliveryRepository.ADD_LIMIT - 1 }
        assertEquals(1, succeeded)
        assertEquals(1, client.adds.get())
        assertEquals(1, s.readsUsedThisHour)
        assertEquals(sample, s.deliveries)
    }

    @Test fun aFailedAddSaysWhyAndStaysOnTheAddScreen() {
        repo.apiKey = "key-1"
        val vm = viewModel()
        client.failAdd = ApiException("Unknown carrier.")
        var succeeded = 0
        vm.addDelivery(newDelivery) { succeeded++ }
        assertEquals("Unknown carrier.", vm.nextMessage())
        // A failed add still counts.
        val s = vm.awaitState { !it.adding && it.addsLeftToday == DeliveryRepository.ADD_LIMIT - 1 }
        assertEquals(0, succeeded)
        assertEquals("no read spent on a failed add", 0, s.readsUsedThisHour)
    }

    @Test fun aSecondAddWhileTheFirstIsRunningIsIgnored() {
        repo.apiKey = "key-1"
        val vm = viewModel()
        client.addGate = CompletableDeferred()
        var succeeded = 0
        vm.addDelivery(newDelivery) { succeeded++ }
        assertTrue(vm.state.value.adding)
        vm.addDelivery(newDelivery) { succeeded++ }
        client.addGate!!.complete(Unit)
        vm.awaitState { !it.adding }
        assertEquals(1, succeeded)
        assertEquals(1, client.adds.get())
    }

    // Settings

    @Test fun mutingIsSavedAndShown() {
        val vm = viewModel()
        vm.setMuted("rm|AB1", true)
        assertEquals(setOf("rm|AB1"), vm.state.value.mutedDeliveries)
        assertEquals(setOf("rm|AB1"), repo.mutedDeliveries)
        vm.setMuted("rm|AB1", false)
        assertTrue(vm.state.value.mutedDeliveries.isEmpty())
        assertTrue(repo.mutedDeliveries.isEmpty())
    }

    @Test fun notificationSettingsAreSavedAndShown() {
        val vm = viewModel()
        val settings = NotificationSettings(level = NotifyLevel.ALL, liveUpdates = false, quietHours = true)
        vm.setNotificationSettings(settings)
        assertEquals(settings, vm.state.value.notificationSettings)
        assertEquals(settings, repo.notificationSettings)
        vm.setNotifications(false)
        assertFalse(vm.state.value.notificationsEnabled)
        assertFalse(repo.notificationsEnabled)
    }

    private fun checkIsQueued(): Boolean =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork("parcel-check").get().any { !it.state.isFinished }

    @Test fun aWidgetKeepsChecksRunningWithNotificationsOff() {
        repo.apiKey = "key-1"
        repo.notificationsEnabled = false
        widgetPlaced = true
        val vm = viewModel()
        vm.awaitState { it.widgetPlaced }
        assertTrue(checkIsQueued())
        assertEquals("planning a check fetches nothing", 0, client.fetches.get())

        // The last widget is removed while the app is in the background: seen on the next resume.
        widgetPlaced = false
        vm.onResumed()
        vm.awaitState { !it.widgetPlaced }
        assertFalse(checkIsQueued())

        vm.setNotifications(true)
        vm.awaitState { it.notificationsEnabled }
        assertTrue(runBlocking { withTimeout(5_000) { while (!checkIsQueued()) kotlinx.coroutines.delay(10); true } })
    }

    @Test fun aWidgetAloneStartsNoChecksWithoutAKey() {
        repo.notificationsEnabled = false
        widgetPlaced = true
        val vm = viewModel()
        vm.awaitState { it.widgetPlaced }
        assertFalse(checkIsQueued())
    }

    @Test fun refreshSettingsAreSavedAndShown() {
        val vm = viewModel()
        val settings = RefreshSettings(RefreshInterval.DAILY, dailyMinuteOfDay = 7 * 60 + 30)
        vm.setRefreshSettings(settings)
        assertEquals(settings, vm.state.value.refreshSettings)
        assertEquals(settings, repo.refreshSettings)
    }

    @Test fun switchingTheAiOffLeavesItOff() {
        val vm = viewModel()
        vm.setOnDeviceAi(false)
        val s = vm.state.value
        assertFalse(s.aiEnabled)
        assertFalse(s.aiAvailable)
        assertFalse(s.aiChecking)
        assertTrue(s.shortTexts.isEmpty())
        assertFalse(repo.onDeviceAiEnabled)
        assertFalse(
            "a dispatch email isn't sent to the AI while it's off",
            vm.enhanceFromText("Your order has shipped with Royal Mail. Tracking number AB123456789GB."),
        )
        assertNull(vm.aiSuggestion.value)
    }

    @Test fun aDeviceWithoutGeminiNanoIsFoundOutWhileTheAiIsOff() {
        val vm = viewModel()
        assertFalse(repo.onDeviceAiEnabled)
        assertEquals(false, vm.awaitState { it.aiSupported != null }.aiSupported)
        assertFalse(vm.state.value.aiEnabled)
    }

    // Share, add and open requests

    @Test fun sharedTextWithATrackingNumberFillsTheAddScreen() {
        val vm = viewModel()
        vm.onSharedText("Good news! Your order has shipped. Tracking number: AB123456789GB")
        assertEquals("AB123456789GB", vm.addPrefill.value?.trackingNumber)
        vm.assertNoMessage()
        vm.consumeAddPrefill()
        assertNull(vm.addPrefill.value)
    }

    @Test fun sharedTextWithoutANumberOpensAnEmptyAddScreenAndSaysSo() {
        val vm = viewModel()
        vm.onSharedText("Thanks for your order!")
        assertEquals(TrackingMatch("", null), vm.addPrefill.value)
        assertEquals("Couldn't find a tracking number in that. Type or paste it in.", vm.nextMessage())
    }

    @Test fun openAddStartsEmpty() {
        val vm = viewModel()
        vm.openAdd()
        assertEquals(TrackingMatch("", null), vm.addPrefill.value)
        vm.consumeAddPrefill()
        assertNull(vm.addPrefill.value)
    }

    @Test fun openDeliveryIsHeldUntilTaken() {
        val vm = viewModel()
        vm.openDelivery("rm|RM123456789GB")
        assertEquals("rm|RM123456789GB", vm.openRequest.value)
        vm.consumeOpenRequest()
        assertNull(vm.openRequest.value)
    }

    private val newDelivery = NewDelivery("AB123456789GB", "rm", "Book", null, null, false)

    /** Parcel, in memory: the sample list, an empty carrier list, and failures on request. */
    private inner class FakeParcel : ParcelClient {
        val fetches = AtomicInteger()
        val adds = AtomicInteger()
        /** Parcel's answer, when it isn't the sample list. */
        @Volatile var json: String? = null
        @Volatile var lastKey: String? = null
        @Volatile var failFetch: Exception? = null
        @Volatile var failAdd: Exception? = null
        /** When set, calls wait for it, to catch the view model mid-request. */
        @Volatile var fetchGate: CompletableDeferred<Unit>? = null
        @Volatile var addGate: CompletableDeferred<Unit>? = null

        override suspend fun fetchDeliveriesJson(apiKey: String): String {
            fetches.incrementAndGet()
            lastKey = apiKey
            fetchGate?.await()
            failFetch?.let { throw it }
            return json ?: sampleJson
        }

        override suspend fun addDelivery(apiKey: String, d: NewDelivery) {
            adds.incrementAndGet()
            addGate?.await()
            failAdd?.let { throw it }
        }

        override suspend fun fetchCarriersJson(): String = "{}"
    }
}
