package com.ricmakepeace.courier.data

import com.google.mlkit.genai.common.FeatureStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.CountDownLatch

/** The widget's AI digest: prompt, strict answer checks, fingerprint and cache. */
class DigestTest {

    @get:Rule val tmp = TemporaryFolder()

    private val shoes = DigestFact("Running shoes", "Nike Pegasus 41 Running Shoes, Black", DeliveryStatus.OUT_FOR_DELIVERY, "expected today")
    private val grinder = DigestFact("Coffee grinder", "Coffee grinder", DeliveryStatus.READY_FOR_PICKUP, "expected by Thursday")
    private val books = DigestFact("Paperback books", "Paperback books", DeliveryStatus.IN_TRANSIT, "expected on Saturday")
    private val socks = DigestFact("Wool socks", "Wool socks", DeliveryStatus.OUT_FOR_DELIVERY, "expected today")
    private val facts = listOf(shoes, grinder, books)

    private fun parse(answer: String, f: List<DigestFact> = facts) = AiPrompts.parseDigest(answer, f)

    private lateinit var savedLocale: Locale

    @Before fun englishDates() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.UK)
    }

    @After fun restoreLocale() = Locale.setDefault(savedLocale)

    // --- Prompt -----------------------------------------------------------------------------

    @Test fun promptListsEachFactAndTheLimit() {
        val prompt = AiPrompts.digest(facts)
        assertTrue(prompt.contains("- Running shoes: out for delivery, expected today"))
        assertTrue(prompt.contains("- Coffee grinder: ready for pickup, expected by Thursday"))
        assertTrue(prompt.contains("- Paperback books: in transit, expected on Saturday"))
        assertTrue(prompt.contains("at most ${AiPrompts.MAX_DIGEST} characters"))
        assertTrue(prompt.endsWith("expected on Saturday")) // nothing after the data
    }

    // --- Accepted answers -------------------------------------------------------------------

    @Test fun acceptsALineMadeOfTheFacts() {
        assertEquals("Shoes arrive today; grinder ready for pickup by Thursday", parse("Shoes arrive today; grinder ready for pickup by Thursday"))
        assertEquals("Shoes arriving today, books on Sat", parse("shoes arriving today, books on Sat."))
        assertEquals("Shoes out for delivery; grinder waiting until Thu", parse("**Shoes out for delivery; grinder waiting until Thu**"))
    }

    @Test fun acceptsWordsFromTheFullNameAndFencesOrQuotes() {
        assertEquals("Pegasus arrive today", parse("```\n\"Pegasus arrive today\"\n```"))
        assertEquals("Shoes arrive today", parse("Summary: Shoes arrive today"))
    }

    @Test fun twoParcelsInOneClauseMustShareTheFact() {
        assertEquals("Shoes and socks arrive today", parse("Shoes and socks arrive today", listOf(shoes, socks)))
        assertNull(parse("Shoes and books arrive today", listOf(shoes, books))) // books aren't due today
    }

    // --- Rejected answers -------------------------------------------------------------------

    @Test fun rejectsInventedPlacesNumbersAndWords() {
        assertNull(parse("Shoes arrive today; grinder at the Tesco locker"))
        assertNull(parse("Shoes arrive today at 3pm"))
        assertNull(parse("3 parcels arrive today"))
        assertNull(parse("Shoes arrive tomorrow"))
        assertNull(parse("Shoes delivered today"))
    }

    @Test fun rejectsAStatusOrDayMovedToAnotherParcel() {
        assertNull(parse("Grinder arrives today; shoes ready for pickup"))
        assertNull(parse("Books waiting until Thursday"))
        assertNull(parse("Shoes arrive Saturday"))
    }

    @Test fun aNamesOwnWordsAreNotItsStatusOrDay() {
        val meal = DigestFact("Ready Meal", "Ready Meal", DeliveryStatus.IN_TRANSIT, "expected on Saturday")
        assertNull(parse("Meal ready", listOf(meal)))
        assertNull(parse("Ready meal ready today", listOf(meal)))
        assertEquals("Ready meal arrives Saturday", parse("Ready meal arrives Saturday", listOf(meal)))
        assertEquals("Meal on its way", parse("Meal on its way", listOf(meal)))
        val monday = DigestFact("Monday Blues vinyl", "Monday Blues vinyl", DeliveryStatus.OUT_FOR_DELIVERY, "expected today")
        assertNull(parse("Vinyl arrives Monday", listOf(monday)))
        assertEquals("Monday Blues vinyl arrives today", parse("Monday Blues vinyl arrives today", listOf(monday)))
    }

    @Test fun rejectsAClauseThatNamesNoParcel() {
        assertNull(parse("Shoes arrive today; all on track"))
        assertNull(parse("Everything arrives today"))
    }

    @Test fun rejectsTooLongEmptyOrNoAnswer() {
        assertNull(parse("Running shoes arrive today; coffee grinder ready for pickup by Thursday; books Saturday"))
        assertNull(parse(""))
        assertNull(parse("none"))
        assertNull(parse("Shoes arrive today", emptyList()))
    }

    @Test fun takesOnlyTheFirstLine() {
        assertEquals("Shoes arrive today", parse("Shoes arrive today\nGrinder is at the Tesco locker"))
    }

    // --- OnDeviceAi.digest ------------------------------------------------------------------

    private class Engine(val answer: String?) : AiEngine {
        var calls = 0
        override suspend fun checkStatus() = FeatureStatus.AVAILABLE
        override suspend fun generate(prompt: String): String? { calls++; return answer }
        override fun download(): Flow<AiDownload> = emptyFlow()
    }

    private fun ai(engine: AiEngine, foreground: Boolean = true) = OnDeviceAi(
        enabled = { true }, engineFactory = { engine }, statusTimeoutMs = 200, generateTimeoutMs = 200,
        log = { _, _ -> }, inForeground = { foreground },
    )

    @Test fun digestIsCheckedEmptyWhenRejectedAndNullWithoutAnAnswer() = runBlocking {
        assertEquals("Shoes arrive today", ai(Engine("Shoes arrive today")).digest(facts))
        assertEquals("", ai(Engine("Shoes arrive at the Tesco locker")).digest(facts))
        assertNull(ai(Engine(null)).digest(facts))
        assertNull(ai(Engine("Shoes arrive today")).digest(emptyList()))
    }

    @Test fun digestIsNeverAskedFromTheBackground() = runBlocking {
        val engine = Engine("Shoes arrive today")
        assertNull(ai(engine, foreground = false).digest(facts))
        assertEquals(0, engine.calls)
    }

    // --- Facts and fingerprint --------------------------------------------------------------

    private val today = LocalDate.of(2026, 11, 16) // a Monday

    private fun delivery(name: String, status: DeliveryStatus, expected: String?, latest: String = "Arrived at the hub", id: String = name) =
        Delivery(
            carrierCode = "rm", description = name, status = status, trackingNumber = id,
            events = listOf(DeliveryEvent(latest, "2026-11-16 08:00", null, null)),
            extraInformation = null, dateExpected = expected, dateExpectedEnd = null,
            timestampExpected = null, timestampExpectedEnd = null,
        )

    private val list = listOf(
        delivery("Paperback books", DeliveryStatus.IN_TRANSIT, "2026-11-21"),
        delivery("Lamp", DeliveryStatus.DELIVERED, null),
        delivery("Running shoes", DeliveryStatus.OUT_FOR_DELIVERY, "2026-11-16"),
    )

    @Test fun factsAreTheActiveOnesSoonestFirstWithShortNames() {
        val f = Digest.facts(list, mapOf("Running shoes" to "Shoes"), today)
        assertEquals(listOf("Shoes", "Paperback books"), f.map { it.name })
        assertEquals("Running shoes", f[0].fullName)
        assertEquals("expected today", f[0].whenSpoken)
        assertEquals("expected on Saturday", f[1].whenSpoken)
    }

    @Test fun fingerprintChangesWithTheDayTheDeliveriesAndTheirNamesButNotTheDeliveredOnes() {
        fun fp(l: List<Delivery>, day: LocalDate = today, short: Map<String, String> = emptyMap()) = Digest.fingerprint(l, day, short)
        val base = fp(list)
        assertEquals(base, fp(list.reversed())) // same set, same order once sorted
        assertEquals(base, fp(list.filter { it.status != DeliveryStatus.DELIVERED }))
        assertEquals(base, fp(list, short = mapOf("Lamp" to "Light"))) // a delivered one's name
        assertNotEquals(base, fp(list, today.plusDays(1)))
        val moved = list.map { if (it.description == "Running shoes") it.copy(status = DeliveryStatus.FAILED_ATTEMPT) else it }
        assertNotEquals(base, fp(moved))
        val newEvent = list.map { if (it.description == "Paperback books") it.copy(events = listOf(DeliveryEvent("Out for delivery", "2026-11-16 09:00", null, null))) else it }
        assertNotEquals(base, fp(newEvent))
        val renamed = list.map { if (it.description == "Paperback books") it.copy(description = "Hardback books") else it }
        assertNotEquals(base, fp(renamed))
        assertNotEquals(base, fp(list, short = mapOf("Running shoes" to "Shoes")))
    }

    @Test fun aSaveCancelledMidWriteStillLeavesMemoryAndFileAlike() = runBlocking {
        val file = File(tmp.root, DigestCache.FILE_NAME)
        val writing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val cache = DigestCache(file) { f, text ->
            writing.countDown()
            release.await()
            writeFileAtomically(f, text)
        }
        val job = launch(Dispatchers.Default) { cache.save(SavedDigest("abc", "Shoes arrive today")) }
        writing.await()
        job.cancel() // e.g. the app's AI run restarted while the file was being written
        release.countDown()
        job.join()
        assertEquals(DigestCache(file).read(), cache.read())
        assertEquals(SavedDigest("abc", "Shoes arrive today"), cache.read())
    }

    @Test fun aFailedWriteChangesNothing() = runBlocking {
        val file = File(tmp.root, DigestCache.FILE_NAME)
        DigestCache(file).save(SavedDigest("old", "Books on Sat"))
        val cache = DigestCache(file) { _, _ -> throw java.io.IOException("disk full") }
        cache.save(SavedDigest("new", "Shoes arrive today"))
        assertEquals(SavedDigest("old", "Books on Sat"), cache.read())
        assertEquals(SavedDigest("old", "Books on Sat"), DigestCache(file).read())
    }

    @Test fun cacheKeepsTheLatestAcrossInstances() = runBlocking {
        val file = File(tmp.root, DigestCache.FILE_NAME)
        assertNull(DigestCache(file).read())
        DigestCache(file).save(SavedDigest("abc", "Shoes arrive today"))
        assertEquals(SavedDigest("abc", "Shoes arrive today"), DigestCache(file).read())
        file.writeText("{ not json")
        assertNull(DigestCache(file).read())
    }
}
