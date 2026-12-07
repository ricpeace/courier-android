package com.ricmakepeace.courier.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicInteger

class DeliveryRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    private var now = 1_800_000_000_000L
    private val client = FakeParcelClient()
    private lateinit var repo: DeliveryRepository

    @Before fun setUp() {
        repo = DeliveryRepository(FakeSharedPreferences(), tmp.newFolder(), client) { now }
        repo.apiKey = "key-1"
    }

    private fun refresh(force: Boolean = true, reserve: Int = 0) = runBlocking { repo.refresh(force, reserve) }

    private fun assertRateLimited(block: () -> Unit) {
        try {
            block()
            fail("expected the call to be refused")
        } catch (e: ApiException) {
            assertTrue(e.rateLimited)
        }
    }

    // a) Hourly read quota

    @Test fun twentyReadsAnHourThenRefused() {
        repeat(DeliveryRepository.READ_LIMIT) { assertNotNull(refresh()) }
        assertEquals(20, repo.readsUsedThisHour())
        assertRateLimited { refresh() }
        assertEquals("a refused read never reaches Parcel", 20, client.fetches.get())
    }

    @Test fun readWindowSlides() {
        repeat(10) { refresh() }
        now += 30 * minute
        repeat(10) { refresh() }
        assertRateLimited { refresh() }

        now += 31 * minute // the first ten are now over an hour old
        assertEquals(10, repo.readsUsedThisHour())
        repeat(10) { assertNotNull(refresh()) }
        assertRateLimited { refresh() }
    }

    @Test fun reserveSkipsQuietlyAndLeavesReadsForTheUser() {
        repeat(16) { refresh() }
        assertNotNull("16 used, 3 reserved: one left for the background", refresh(reserve = 3))
        assertNull("17 used: the last 3 are the user's", refresh(reserve = 3))
        assertEquals(17, client.fetches.get())
        assertEquals(17, repo.readsUsedThisHour())
        repeat(3) { assertNotNull("the user can still spend them", refresh()) }
    }

    @Test fun failedReadStillCountsAndKeepsTheSavedCopy() = runBlocking {
        repo.refresh(force = true)
        val updated = repo.lastUpdated
        now += 10 * minute
        client.failFetch = ApiException("Parcel server error (500).")
        try {
            repo.refresh(force = true)
            fail("expected the error to reach the caller")
        } catch (e: ApiException) {
            assertFalse(e.rateLimited)
        }
        assertEquals("Parcel counts failed calls", 2, repo.readsUsedThisHour())
        assertEquals(updated, repo.lastUpdated)
        assertEquals(now, repo.lastAttempt)
        assertEquals(1, repo.cachedDeliveries()?.size)
    }

    // b) Daily add quota

    @Test fun twentyAddsADayThenRefused() = runBlocking {
        repeat(DeliveryRepository.ADD_LIMIT) { repo.addDelivery(newDelivery(it)) }
        assertEquals(0, repo.addsLeftToday())
        try {
            repo.addDelivery(newDelivery(99))
            fail("expected the add to be refused")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("20 new deliveries a day"))
        }
        assertEquals(20, client.adds.get())

        now += day + 1
        assertEquals(20, repo.addsLeftToday())
    }

    @Test fun concurrentAddsNeverOverspend() = runBlocking {
        val results = (1..30).map { i ->
            async(Dispatchers.Default) { runCatching { repo.addDelivery(newDelivery(i)) }.isSuccess }
        }.awaitAll()
        assertEquals(20, results.count { it })
        assertEquals(20, client.adds.get())
        assertEquals(0, repo.addsLeftToday())
    }

    @Test fun failedAddStillCounts() = runBlocking {
        client.failAdd = ApiException("Unknown carrier.")
        runCatching { repo.addDelivery(newDelivery(1)) }
        assertEquals(19, repo.addsLeftToday())
    }

    // c) Changing the API key

    @Test fun sameKeyWithSpacesKeepsTheSavedList() = runBlocking {
        repo.refresh(force = true)
        val updated = repo.lastUpdated
        assertFalse(repo.replaceApiKey("  key-1  "))
        assertEquals("key-1", repo.apiKey)
        assertEquals(1, repo.cachedDeliveries()?.size)
        assertEquals(updated, repo.lastUpdated)
    }

    @Test fun newKeyClearsTheSavedList() = runBlocking {
        repo.refresh(force = true)
        assertTrue(repo.replaceApiKey("key-2"))
        assertEquals("key-2", repo.apiKey)
        assertNull(repo.cachedDeliveries())
        assertEquals(0, repo.lastUpdated)
        assertEquals(0, repo.lastAttempt)
    }

    // d) Minimum age for automatic refreshes

    @Test fun automaticRefreshSkippedWhenRecent() {
        assertNotNull(refresh(force = true))
        now += 4 * minute
        assertNull(refresh(force = false))
        assertEquals("a skipped refresh spends nothing", 1, repo.readsUsedThisHour())
        assertNotNull("pull to refresh ignores the minimum", refresh(force = true))
        now += 5 * minute + 1
        assertNotNull(refresh(force = false))
        assertEquals(3, client.fetches.get())
    }

    @Test fun refreshWithoutKeyFailsWithoutSpending() {
        repo.apiKey = null
        try {
            refresh()
            fail("expected an error")
        } catch (e: ApiException) {
            assertFalse(e.rateLimited)
        }
        assertEquals(0, repo.readsUsedThisHour())
    }

    @Test fun refreshReportsPreviousAndCurrent() {
        val first = refresh()!!
        assertNull(first.previous)
        val second = refresh()!!
        assertEquals(first.current, second.previous)
    }

    // "Too many requests" from Parcel (another device used the shared budget)

    @Test fun tooManyRequestsStartsACooldown() {
        client.failFetch = ApiException("Parcel's request limit has been reached.", rateLimited = true)
        assertRateLimited { refresh() }
        assertEquals(now + 15 * minute, repo.rateLimitedUntil)

        now += 6 * minute
        assertNull("background and resume checks skip quietly", refresh(force = false))
        try {
            refresh(force = true)
            fail("expected the cooldown to be reported")
        } catch (e: ApiException) {
            assertTrue(e.rateLimited)
            assertTrue(e.message!!, e.message!!.contains("Try again in 9 min"))
        }
        assertEquals("nothing sent during the cooldown", 1, client.fetches.get())
        assertEquals(1, repo.readsUsedThisHour())

        now += 9 * minute
        client.failFetch = null
        assertNotNull(refresh(force = false))
    }

    @Test fun newKeyClearsTheCooldown() = runBlocking {
        client.failFetch = ApiException("Too many requests.", rateLimited = true)
        runCatching { repo.refresh(force = true) }
        assertTrue(repo.rateLimitedUntil > now)
        repo.replaceApiKey("key-2")
        assertEquals(0, repo.rateLimitedUntil)
    }

    @Test fun otherErrorsDontStartACooldown() {
        client.failFetch = ApiException("Parcel server error (500).")
        runCatching { refresh() }
        assertEquals(0, repo.rateLimitedUntil)
    }

    // A refused API key

    private val rejected = ApiException("Parcel didn't accept the API key.", keyRejected = true)

    @Test fun refusedKeyIsRememberedAfterTwoRefusalsRunning() {
        assertFalse(repo.keyRejected)
        client.failFetch = rejected
        runCatching { refresh() }
        assertFalse("one refusal could be a hiccup at Parcel's end", repo.keyRejected)
        runCatching { refresh() }
        assertTrue(repo.keyRejected)
        assertEquals("no cooldown: opening the app may try again", 0, repo.rateLimitedUntil)
    }

    @Test fun otherFailuresDontMarkTheKeyRejected() {
        client.failFetch = ApiException("Parcel server error (500).")
        runCatching { refresh() }
        client.failFetch = ApiException("Too many requests.", rateLimited = true)
        runCatching { refresh() }
        assertFalse(repo.keyRejected)
    }

    @Test fun successfulRefreshClearsTheRejection() {
        client.failFetch = rejected
        runCatching { refresh() }
        runCatching { refresh() }
        assertTrue(repo.keyRejected)
        client.failFetch = null
        assertNotNull(refresh())
        assertFalse(repo.keyRejected)
    }

    @Test fun refusalsEitherSideOfASuccessDontAddUp() {
        client.failFetch = rejected
        runCatching { refresh() }
        client.failFetch = null
        assertNotNull(refresh())
        client.failFetch = rejected
        runCatching { refresh() }
        assertFalse(repo.keyRejected)
    }

    @Test fun newKeyClearsTheRejection() = runBlocking {
        client.failFetch = rejected
        repeat(2) { runCatching { repo.refresh(force = true) } }
        assertTrue(repo.keyRejected)
        repo.replaceApiKey("key-2")
        assertFalse(repo.keyRejected)
    }

    @Test fun signOutClearsTheRejection() = runBlocking {
        client.failFetch = rejected
        repeat(2) { runCatching { repo.refresh(force = true) } }
        repo.signOut()
        assertFalse(repo.keyRejected)
    }

    // Notification state follows Parcel's list

    @Test fun refreshForgetsMutesForParcelsNoLongerListed() {
        val listed = "rm|AB123456789GB"
        repo.setMuted(listed, true)
        repo.setMuted("dpduk|gone", true)
        repo.dismissLive("dpduk|gone")
        refresh()
        assertEquals(setOf(listed), repo.mutedDeliveries)
        assertEquals(emptySet<String>(), repo.liveDismissed)
    }

    private fun newDelivery(i: Int) = NewDelivery("TRACK$i", "rm", "Parcel $i", null, null, false)
}

private class FakeParcelClient : ParcelClient {
    val fetches = AtomicInteger()
    val adds = AtomicInteger()
    @Volatile var failFetch: Exception? = null
    @Volatile var failAdd: Exception? = null

    override suspend fun fetchDeliveriesJson(apiKey: String): String {
        fetches.incrementAndGet()
        failFetch?.let { throw it }
        return """{"success":true,"deliveries":[{"carrier_code":"rm","description":"Book","status_code":2,
            "tracking_number":"AB123456789GB","events":[{"event":"In transit","date":"2026-11-10 09:00:00"}]}]}"""
    }

    override suspend fun addDelivery(apiKey: String, d: NewDelivery) {
        adds.incrementAndGet()
        failAdd?.let { throw it }
    }

    override suspend fun fetchCarriersJson(): String = "{}"
}
