package com.ricmakepeace.courier.data

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class OnDeviceAiTest {

    private val carriers = listOf(
        Carrier("rm", "Royal Mail", listOf("RM"), 1),
        Carrier("dpduk", "DPD UK", listOf("DPD"), 1),
        Carrier("myher", "Evri", listOf("Hermes"), 0),
        Carrier("ups", "UPS", emptyList(), 0),
    )

    private val dispatchEmail = """
        Good news! Your order #1234-5678 has shipped with Royal Mail.
        Tracking number: AB 1234 5678 9GB
        Item: Sony WH-1000XM6 headphones
        Delivering to: 10 High Street, Bristol BS1 4DJ
    """.trimIndent()

    private val longName = "Finish Dishwasher Cleaner, Lemon, For a Deep Clean"
    private val depotUpdate = "Your parcel is at the delivery depot and we'll let you know when it's out for delivery"

    /** A configurable stand-in for AICore that counts how often it is asked. */
    private class FakeEngine(
        val status: suspend () -> Int = { FeatureStatus.AVAILABLE },
        val answer: suspend (String) -> String? = { null },
        val downloads: () -> Flow<AiDownload> = { emptyFlow() },
    ) : AiEngine {
        var statusCalls = 0
        var generateCalls = 0
        override suspend fun checkStatus(): Int { statusCalls++; return status() }
        override suspend fun generate(prompt: String): String? { generateCalls++; return answer(prompt) }
        override fun download(): Flow<AiDownload> = downloads()
    }

    private fun ai(
        engine: AiEngine,
        enabled: Boolean = true,
        now: () -> Long = { 0L },
        onCreate: () -> Unit = {},
        inForeground: () -> Boolean = { true },
        awaitForeground: suspend () -> Boolean = { inForeground() },
    ) = OnDeviceAi(
        enabled = { enabled },
        engineFactory = { onCreate(); engine },
        statusTimeoutMs = 200,
        generateTimeoutMs = 200,
        now = now,
        log = { _, _ -> },
        inForeground = inForeground,
        awaitForeground = awaitForeground,
    )

    private suspend fun assertAllNull(ai: OnDeviceAi) {
        assertNull(ai.extractDeliveryDetailsReply(dispatchEmail, carriers).valueOrNull)
        assertNull(ai.shorten(ShortKind.NAME, longName))
        assertNull(ai.normalizeHubLocationReply("LANGLEY HWDC", listOf("Bristol")).valueOrNull)
    }

    // --- Unavailable paths -------------------------------------------------------------------

    @Test fun switchedOffNeverTouchesAiCore() = runBlocking {
        var created = 0
        val engine = FakeEngine()
        val ai = ai(engine, enabled = false, onCreate = { created++ })
        assertFalse(ai.isAvailable())
        assertAllNull(ai)
        assertEquals(0, created)
        assertEquals(0, engine.statusCalls)
    }

    // --- Device support (greys out the Settings switch) ---------------------------------------

    @Test fun deviceSupportIsAskedEvenWhileSwitchedOff() = runBlocking {
        assertEquals(true, ai(FakeEngine(), enabled = false).deviceSupport())
        // Not downloaded yet still counts as supported: Settings offers the download.
        assertEquals(true, ai(FakeEngine(status = { FeatureStatus.DOWNLOADABLE }), enabled = false).deviceSupport())
        assertEquals(false, ai(FakeEngine(status = { FeatureStatus.UNAVAILABLE }), enabled = false).deviceSupport())
    }

    @Test fun deviceSupportIsNoOnlyForAFirmNo() = runBlocking {
        fun failing(code: Int) = FakeEngine(status = { throw GenAiException(null, code) })
        assertEquals(false, ai(failing(GenAiException.ErrorCode.NOT_SUPPORTED)).deviceSupport())
        assertEquals(false, ai(failing(GenAiException.ErrorCode.AICORE_INCOMPATIBLE)).deviceSupport())
        assertEquals(false, ai(FakeEngine(status = { throw NoClassDefFoundError("AICore") })).deviceSupport())
        // Busy, other errors, a slow answer or the app not in front: unknown, so the switch stays usable.
        assertNull(ai(FakeEngine(status = { throw AiNotNowException(GenAiException(null, GenAiException.ErrorCode.BUSY)) })).deviceSupport())
        assertNull(ai(failing(GenAiException.ErrorCode.UNKNOWN)).deviceSupport())
        assertNull(ai(FakeEngine(status = { awaitCancellation() })).deviceSupport())
        val engine = FakeEngine(status = { FeatureStatus.UNAVAILABLE })
        assertNull(ai(engine, inForeground = { false }).deviceSupport())
        assertEquals(0, engine.statusCalls)
    }

    @Test fun deviceSupportDoesNotTripTheBreaker() = runBlocking {
        val ai = ai(FakeEngine(status = { throw GenAiException(null, GenAiException.ErrorCode.UNKNOWN) }))
        assertNull(ai.deviceSupport())
        assertFalse(ai.isTripped)
    }

    // --- Foreground only (AICore refuses apps in the background) ------------------------------

    @Test fun inTheBackgroundAiCoreIsNeverAskedAndNothingTrips() = runBlocking {
        var foreground = false
        val engine = FakeEngine(answer = { "Finish Dishwasher Cleaner" })
        val ai = ai(engine, inForeground = { foreground })
        assertFalse(ai.isAvailable())
        repeat(OnDeviceAi.MAX_FAILURES + 1) { assertAllNull(ai) }
        assertEquals(0, engine.statusCalls)
        assertEquals(0, engine.generateCalls)
        assertFalse(ai.isTripped)
        foreground = true // the app is opened: everything works
        assertTrue(ai.isAvailable())
        assertEquals("Finish Dishwasher Cleaner", ai.shorten(ShortKind.NAME, longName))
    }

    @Test fun goingToTheBackgroundAfterTheCheckStillAsksNothing() = runBlocking {
        var foreground = true
        val engine = FakeEngine(answer = { "Finish Dishwasher Cleaner" })
        val ai = ai(engine, inForeground = { foreground })
        assertTrue(ai.isAvailable())
        foreground = false
        assertNull(ai.shorten(ShortKind.NAME, longName))
        assertEquals(0, engine.generateCalls)
        assertFalse(ai.isTripped)
    }

    @Test fun failuresAfterTheAppLeftTheForegroundDontCount() = runBlocking {
        var foreground = true
        val engine = FakeEngine(answer = {
            foreground = false // the user leaves mid-request; AICore stops answering
            awaitCancellation()
        })
        val ai = ai(engine, inForeground = { foreground })
        repeat(OnDeviceAi.MAX_FAILURES + 1) {
            foreground = true
            assertNull(ai.shorten(ShortKind.NAME, longName))
        }
        assertFalse(ai.isTripped)
    }

    @Test fun aRefusalByTheGateIsNotNowSoNothingNegativeIsKept() = runBlocking {
        var foreground = false
        val engine = FakeEngine(answer = { prompt ->
            when {
                "Title:" in prompt -> "Finish Dishwasher Cleaner"
                "scan location" in prompt -> "Langley, United Kingdom"
                else -> """{"trackingNumber": "AB123456789GB"}"""
            }
        })
        val ai = ai(engine, inForeground = { foreground })
        assertEquals(AiAvailability.NOT_NOW, ai.availability())
        assertEquals(AiReply.NotNow, ai.extractDeliveryDetailsReply(dispatchEmail, carriers))
        assertEquals(AiReply.NotNow, ai.normalizeHubLocationReply("LANGLEY HWDC", emptyList()))
        // ShortTexts keeps nothing for a refusal (not even "no shorter version"), so it asks again later.
        val texts = ShortTexts(java.io.File.createTempFile("short", ".json").apply { delete(); deleteOnExit() }, ai::shorten)
        texts.fill(listOf(ShortKind.NAME to longName)) {}
        assertTrue(texts.known().isEmpty())
        assertEquals(0, engine.generateCalls)

        foreground = true
        assertEquals(AiAvailability.READY, ai.availability())
        assertEquals("Langley, United Kingdom", ai.normalizeHubLocationReply("LANGLEY HWDC", emptyList()).valueOrNull)
        texts.fill(listOf(ShortKind.NAME to longName)) {}
        assertEquals(mapOf(longName to "Finish Dishwasher Cleaner"), texts.known())
    }

    @Test fun aShareWaitsForAResumeOnlyWhenTheAppWasntInFront() = runBlocking {
        // A cold start: the gate refused because the app wasn't in front yet.
        val background = ai(FakeEngine(), inForeground = { false })
        val refused = background.extractDeliveryDetailsReply(dispatchEmail, carriers)
        assertTrue(refused.worthAskingOnResume(background.isInForegroundNow()))
        // AICore busy (or out of quota) while the app is open: no point waiting, fall through.
        val busy = ai(FakeEngine(answer = { throw AiNotNowException(GenAiException(null, GenAiException.ErrorCode.BUSY)) }))
        val declined = busy.extractDeliveryDetailsReply(dispatchEmail, carriers)
        assertEquals(AiReply.NotNow, declined)
        assertFalse(declined.worthAskingOnResume(busy.isInForegroundNow()))
        // An answer, or no answer at all, is never worth waiting for.
        assertFalse(AiReply.Answered(null).worthAskingOnResume(false))
        assertFalse(AiReply.NoAnswer.worthAskingOnResume(false))
    }

    @Test fun anUnusableAnswerIsAnsweredNotNotNow() = runBlocking {
        val ai = ai(FakeEngine(answer = { "UNKNOWN" }))
        assertEquals(AiReply.Answered(null), ai.normalizeHubLocationReply("LANGLEY HWDC", emptyList()))
        assertEquals(AiReply.NoAnswer, ai(FakeEngine(answer = { null })).normalizeHubLocationReply("LANGLEY HWDC", emptyList()))
    }

    // --- ForegroundGate --------------------------------------------------------------------

    @Test fun gateSaysYesAtOnceWhenTheImportanceIsForeground() = runBlocking {
        var checks = 0
        val gate = ForegroundGate({ checks++; true }, { false }, { true })
        assertTrue(gate.await())
        assertEquals(1, checks)
    }

    @Test fun gateWaitsForTheImportanceOnAColdStart() = runBlocking {
        var checks = 0
        // A share started the app: no activity has started yet and the importance lags a moment.
        val gate = ForegroundGate({ ++checks >= 4 }, processStarted = { false }, everStarted = { false }, maxWaitMs = 1_000, pollMs = 5)
        assertTrue(gate.await())
        assertEquals(4, checks)
    }

    @Test fun gateWaitsWhileTheAppIsOpenButGivesUp() = runBlocking {
        val gate = ForegroundGate({ false }, processStarted = { true }, everStarted = { true }, maxWaitMs = 100, pollMs = 5)
        val started = System.nanoTime()
        assertFalse(gate.await())
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("waited $ms ms", ms in 90..1_000)
    }

    @Test fun gateRefusesAtOnceInTheBackgroundAfterTheAppWasOpen() = runBlocking {
        var checks = 0
        val gate = ForegroundGate({ checks++; false }, processStarted = { false }, everStarted = { true }, maxWaitMs = 10_000, pollMs = 5)
        val started = System.nanoTime()
        assertFalse(gate.await())
        assertTrue((System.nanoTime() - started) / 1_000_000 < 500)
        assertEquals(1, checks)
    }

    @Test fun mlKitNotNowErrorsBecomeAiNotNowException() {
        for (code in listOf(
            GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED,
            GenAiException.ErrorCode.BUSY,
            GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED,
        )) {
            val e = GenAiException(null, code)
            try {
                notNowAware<Unit> { throw java.util.concurrent.ExecutionException(e) }
                fail("no exception for $code")
            } catch (thrown: AiNotNowException) {
                assertTrue(thrown.cause === e)
            }
        }
        val real = GenAiException(null, GenAiException.ErrorCode.NOT_AVAILABLE)
        try {
            notNowAware<Unit> { throw real }
            fail("no exception")
        } catch (thrown: GenAiException) {
            assertTrue(thrown === real) // a real failure stays one
        }
        assertEquals(42, notNowAware { 42 })
    }

    @Test fun aiCoreSayingNotNowNeverTripsTheBreaker() = runBlocking {
        var notNow = true
        val engine = FakeEngine(answer = {
            if (notNow) throw AiNotNowException(GenAiException(null, GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED)) else "Finish Dishwasher Cleaner"
        })
        val ai = ai(engine)
        repeat(OnDeviceAi.MAX_FAILURES * 2) { assertNull(ai.shorten(ShortKind.NAME, longName)) }
        assertFalse(ai.isTripped)
        assertTrue(ai.isAvailable())
        notNow = false
        assertEquals("Finish Dishwasher Cleaner", ai.shorten(ShortKind.NAME, longName))
    }

    @Test fun notNowFromTheStatusCheckIsNoVerdict() = runBlocking {
        var notNow = true
        val engine = FakeEngine(status = {
            if (notNow) throw AiNotNowException(GenAiException(null, GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED)) else FeatureStatus.AVAILABLE
        })
        val ai = ai(engine)
        assertFalse(ai.isAvailable())
        assertFalse(ai.isTripped)
        assertNull(ai.problem)
        notNow = false
        assertTrue(ai.isAvailable()) // asked again straight away
        assertEquals(2, engine.statusCalls)
    }

    @Test fun onlyBackgroundBusyAndQuotaErrorsCountAsNotNow() {
        for (code in listOf(GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED, GenAiException.ErrorCode.BUSY, GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED)) {
            val e = GenAiException(null, code)
            assertTrue("$code", notNowCause(e) === e)
            assertTrue("$code wrapped", notNowCause(java.util.concurrent.ExecutionException(e)) === e)
        }
        for (code in listOf(GenAiException.ErrorCode.NOT_AVAILABLE, GenAiException.ErrorCode.UNKNOWN, GenAiException.ErrorCode.REQUEST_TOO_LARGE)) {
            assertNull("$code", notNowCause(GenAiException(null, code)))
        }
        assertNull(notNowCause(IllegalStateException("AICore not installed")))
    }

    @Test fun unavailableTripsTheBreakerAndIsAskedOnce() = runBlocking {
        val engine = FakeEngine(status = { FeatureStatus.UNAVAILABLE })
        val ai = ai(engine)
        assertFalse(ai.isAvailable())
        assertTrue(ai.isTripped)
        assertFalse(ai.isAvailable())
        assertAllNull(ai)
        assertEquals(1, engine.statusCalls)
        assertEquals(0, engine.generateCalls)
    }

    @Test fun exceptionFromStatusTripsTheBreaker() = runBlocking {
        val engine = FakeEngine(status = { throw IllegalStateException("AICore not installed") })
        val ai = ai(engine)
        assertFalse(ai.isAvailable())
        assertTrue(ai.isTripped)
        assertAllNull(ai)
        assertEquals(1, engine.statusCalls)
    }

    @Test fun errorFromCreatingTheClientTripsTheBreaker() = runBlocking {
        var created = 0
        val ai = ai(FakeEngine(), onCreate = { created++; throw NoClassDefFoundError("com/google/android/aicore") })
        assertFalse(ai.isAvailable())
        assertTrue(ai.isTripped)
        assertAllNull(ai)
        assertEquals(1, created)
    }

    @Test fun slowStatusTimesOutAndTripsTheBreaker() = runBlocking {
        val engine = FakeEngine(status = { awaitCancellation() })
        val ai = ai(engine)
        val started = System.nanoTime()
        assertFalse(ai.isAvailable())
        assertTrue((System.nanoTime() - started) / 1_000_000 < 2_000)
        assertTrue(ai.isTripped)
        assertAllNull(ai)
        assertEquals(1, engine.statusCalls)
    }

    @Test fun downloadableIsNotUsedButAskedAgainLater() = runBlocking {
        var clock = 0L
        var status = FeatureStatus.DOWNLOADABLE
        val engine = FakeEngine(status = { status })
        val ai = ai(engine, now = { clock })
        assertFalse(ai.isAvailable())
        assertFalse(ai.isTripped)
        assertFalse(ai.isAvailable()) // within the recheck window: not asked again
        assertEquals(1, engine.statusCalls)
        status = FeatureStatus.AVAILABLE
        clock += OnDeviceAi.RECHECK_MS + 1
        assertTrue(ai.isAvailable())
        assertEquals(2, engine.statusCalls)
    }

    @Test fun problemSaysWhy() = runBlocking {
        val missing = ai(FakeEngine(status = { FeatureStatus.DOWNLOADABLE }))
        assertFalse(missing.isAvailable())
        assertTrue(missing.problem!!.contains("isn't downloaded"))
        val slow = ai(FakeEngine(status = { awaitCancellation() }))
        assertFalse(slow.isAvailable())
        assertTrue(slow.problem!!.contains("didn't answer"))
        val broken = ai(FakeEngine(status = { throw IllegalStateException("bind failed") }))
        assertFalse(broken.isAvailable())
        assertTrue(broken.problem!!.contains("bind failed"))
    }

    @Test fun resetAllowsAFreshCheck() = runBlocking {
        var status = FeatureStatus.UNAVAILABLE
        val engine = FakeEngine(status = { status })
        val ai = ai(engine)
        assertFalse(ai.isAvailable())
        assertTrue(ai.isTripped)
        status = FeatureStatus.AVAILABLE
        assertFalse(ai.isAvailable()) // still tripped
        ai.reset()
        assertTrue(ai.isAvailable())
        assertNull(ai.problem)
        assertEquals(2, engine.statusCalls)
    }

    @Test fun downloadIsOfferedOnlyWhenAiCoreSaysSo() = runBlocking {
        val downloadable = ai(FakeEngine(status = { FeatureStatus.DOWNLOADABLE }))
        assertFalse(downloadable.isAvailable())
        assertTrue(downloadable.isDownloadable)
        val unavailable = ai(FakeEngine(status = { FeatureStatus.UNAVAILABLE }))
        assertFalse(unavailable.isAvailable())
        assertFalse(unavailable.isDownloadable)
        val ready = ai(FakeEngine())
        assertTrue(ready.isAvailable())
        assertFalse(ready.isDownloadable)
    }

    @Test fun downloadPassesProgressThroughThenAFreshCheckFindsTheModel() = runBlocking {
        var status = FeatureStatus.DOWNLOADABLE
        val steps = listOf(AiDownload.Started(100), AiDownload.Progress(40), AiDownload.Progress(100), AiDownload.Done)
        val ai = ai(FakeEngine(status = { status }, downloads = { flow { steps.forEach { emit(it) }; status = FeatureStatus.AVAILABLE } }))
        assertFalse(ai.isAvailable())
        assertEquals(steps, ai.download().toList())
        ai.reset()
        assertTrue(ai.isAvailable())
    }

    @Test fun downloadErrorsBecomeFailedNotExceptions() = runBlocking {
        val throwing = ai(FakeEngine(downloads = { flow { emit(AiDownload.Started(10)); throw IllegalStateException("no network") } }))
        val steps = throwing.download().toList()
        assertEquals(AiDownload.Started(10), steps.first())
        assertEquals(AiDownload.Failed("no network"), steps.last())
        val noClient = ai(FakeEngine(), onCreate = { throw NoClassDefFoundError("aicore") })
        assertTrue(noClient.download().toList().single() is AiDownload.Failed)
        val failed = ai(FakeEngine(downloads = { flowOf(AiDownload.Failed("storage full")) }))
        assertEquals(listOf(AiDownload.Failed("storage full")), failed.download().toList())
    }

    @Test fun generationFailuresReturnNullAndEventuallyTrip() = runBlocking {
        val engine = FakeEngine(answer = { throw RuntimeException("model busy") })
        val ai = ai(engine)
        assertTrue(ai.isAvailable())
        repeat(OnDeviceAi.MAX_FAILURES) { assertNull(ai.normalizeHubLocationReply("CROYDON AMC", emptyList()).valueOrNull) }
        assertTrue(ai.isTripped)
        assertFalse(ai.isAvailable())
        assertAllNull(ai)
        assertEquals(OnDeviceAi.MAX_FAILURES, engine.generateCalls)
    }

    @Test fun slowGenerationTimesOut() = runBlocking {
        val ai = ai(FakeEngine(answer = { delay(10_000); "Croydon, United Kingdom" }))
        assertNull(ai.normalizeHubLocationReply("CROYDON AMC", emptyList()).valueOrNull)
        assertFalse(ai.isTripped) // one slow answer isn't enough to give up
    }

    @Test fun callerCancellationIsPassedOn() = runBlocking {
        val ai = ai(FakeEngine(answer = { awaitCancellation() }))
        val job = async { ai.shorten(ShortKind.UPDATE, depotUpdate) }
        yield()
        delay(20)
        job.cancel()
        try {
            job.await()
            fail("expected cancellation")
        } catch (_: CancellationException) {
        }
    }

    // --- Available path ----------------------------------------------------------------------

    @Test fun availableEngineAnswersAllThree() = runBlocking {
        val engine = FakeEngine(answer = { prompt ->
            when {
                prompt.startsWith("Extract") -> """```json
                    {"trackingNumber": "AB123456789GB", "carrierCode": "rm", "description": "Sony headphones", "postcode": "BS1 4DJ"}
                    ```"""
                prompt.startsWith("Shorten") -> "Finish Dishwasher Cleaner"
                else -> "Slough, United Kingdom"
            }
        })
        val ai = ai(engine)
        assertTrue(ai.isAvailable())
        assertEquals(
            ExtractedDelivery("AB123456789GB", "rm", "Sony headphones", "BS1 4DJ"),
            ai.extractDeliveryDetailsReply(dispatchEmail, carriers).valueOrNull,
        )
        assertEquals("Finish Dishwasher Cleaner", ai.shorten(ShortKind.NAME, longName))
        // An answer that fails the checks means "no shorter version": the original comes back.
        assertEquals(depotUpdate, ai.shorten(ShortKind.UPDATE, depotUpdate))
        assertEquals("Slough, United Kingdom", ai.normalizeHubLocationReply("LANGLEY HWDC", listOf("Bristol")).valueOrNull)
        assertEquals(1, engine.statusCalls)
    }

    // --- Parsers ------------------------------------------------------------------------------

    @Test fun extractionParsesPlainJson() {
        val r = AiPrompts.parseExtraction(
            """{"trackingNumber": "AB123456789GB", "carrierCode": "rm", "description": "Headphones", "postcode": "bs1 4dj"}""",
            dispatchEmail, carriers,
        )
        assertEquals(ExtractedDelivery("AB123456789GB", "rm", "Headphones", "BS1 4DJ"), r)
    }

    @Test fun extractionFindsJsonInsideChatter() {
        val r = AiPrompts.parseExtraction(
            "Sure! Here it is:\n```\n{\"trackingNumber\": \"AB 1234 5678 9GB\", \"carrierCode\": null}\n```\nHope that helps.",
            dispatchEmail, carriers,
        )
        assertEquals(ExtractedDelivery("AB123456789GB", null, null, null), r)
    }

    @Test fun extractionMapsCarrierNamesAndDropsUnknownCodes() {
        val byName = AiPrompts.parseExtraction("""{"carrierCode": "Royal Mail"}""", dispatchEmail, carriers)
        assertEquals("rm", byName?.carrierCode)
        val byAlias = AiPrompts.parseExtraction("""{"carrierCode": "hermes"}""", dispatchEmail, carriers)
        assertEquals("myher", byAlias?.carrierCode)
        // A made-up carrier code, and nothing else, leaves nothing to use.
        assertNull(AiPrompts.parseExtraction("""{"carrierCode": "royalmail_uk_express"}""", dispatchEmail, carriers))
    }

    @Test fun extractionRejectsInventedNumbersAndPostcodes() {
        val r = AiPrompts.parseExtraction(
            """{"trackingNumber": "ZZ999999999GB", "postcode": "SW1A 1AA", "description": "Headphones"}""",
            dispatchEmail, carriers,
        )
        assertEquals(ExtractedDelivery(null, null, "Headphones", null), r)
    }

    @Test fun extractionRejectsTheOrderNumber() {
        // "1234-5678" is the order number, and "1234 5678" is also just a piece of AB 1234 5678 9GB.
        val r = AiPrompts.parseExtraction("""{"trackingNumber": "1234-5678", "description": "Headphones"}""", dispatchEmail, carriers)
        assertEquals(ExtractedDelivery(null, null, "Headphones", null), r)
    }

    @Test fun extractionRejectsLabelledReferenceNumbers() {
        val email = "Order no. 88812345678. Invoice 55512345678. Questions? Tel: 0800 123 4567. Your DPD parcel 15976599678709 is on its way."
        for (wrong in listOf("88812345678", "55512345678", "08001234567")) {
            assertNull(wrong, AiPrompts.parseExtraction("{\"trackingNumber\": \"$wrong\"}", email, carriers))
        }
        assertEquals("15976599678709", AiPrompts.parseExtraction("{\"trackingNumber\": \"15976599678709\"}", email, carriers)?.trackingNumber)
        // A number in a carrier's own format is kept even straight after "order".
        val amazon = "Your order TBA303030303030 has shipped"
        assertEquals("TBA303030303030", AiPrompts.parseExtraction("{\"trackingNumber\": \"TBA303030303030\"}", amazon, carriers)?.trackingNumber)
    }

    @Test fun extractionNeedsAWholeNumberNotOneRunAcrossWords() {
        // In the text as letters and digits only, but it starts inside "SN12345678".
        assertNull(AiPrompts.parseExtraction("{\"trackingNumber\": \"12345678\"}", "Box SN12345678 is ready to collect", carriers))
        // Spread over "12, 3456 7890": a comma isn't how a number is split.
        assertNull(AiPrompts.parseExtraction("{\"trackingNumber\": \"1234567890\"}", "Deliver to Unit 12, 3456 7890 Park Road", carriers))
        // Spaces, dashes and dots are.
        assertEquals("1Z999AA10123456784", AiPrompts.parseExtraction("{\"trackingNumber\": \"1Z999AA10123456784\"}", "UPS: 1Z 999 AA1 01 2345 6784.", carriers)?.trackingNumber)
    }

    @Test fun extractionHintsSkipCarrierNamesInsideWords() {
        val text = "Sorry if you were upset: our groups hub is busy. Royal Mail parcel AB123456789GB is on its way."
        val p = AiPrompts.extraction(text, carriers)
        assertTrue(p.contains("rm = Royal Mail"))
        assertFalse(p.contains("ups = UPS"))
        assertTrue(AiPrompts.extraction("Shipped with UPS: 1Z999AA10123456784", carriers).contains("ups = UPS"))
    }

    @Test fun extractionTreatsPlaceholdersAsMissing() {
        assertNull(
            AiPrompts.parseExtraction(
                """{"trackingNumber": "null", "carrierCode": "unknown", "description": "N/A", "postcode": ""}""",
                dispatchEmail, carriers,
            ),
        )
    }

    @Test fun extractionSurvivesMalformedOutput() {
        for (bad in listOf("", "no json here", "{", "}{", "{\"trackingNumber\": ", "[1,2,3]", "```json\n```", "{\"trackingNumber\": 42}")) {
            AiPrompts.parseExtraction(bad, dispatchEmail, carriers) // must not throw
        }
        assertNull(AiPrompts.parseExtraction("{\"trackingNumber\": ", dispatchEmail, carriers))
    }

    @Test fun extractionDropsOverlongDescriptions() {
        val long = "x".repeat(200)
        assertNull(AiPrompts.parseExtraction("""{"description": "$long"}""", dispatchEmail, carriers))
    }

    @Test fun shorteningKeepsTheSourcesWords() {
        assertEquals("Finish Dishwasher Cleaner", AiPrompts.parseShortening(ShortKind.NAME, "Finish Dishwasher Cleaner", longName))
        assertEquals(
            "Dr. Beckmann Washing Machine Cleaner",
            AiPrompts.parseShortening(
                ShortKind.NAME, "\"Dr. Beckmann Washing Machine Cleaner.\"",
                "Dr. Beckmann Service-it Washing Machine Cleaner, Odour Remover, 250 g",
            ),
        )
        assertEquals("Parcel is at the delivery depot", AiPrompts.parseShortening(ShortKind.UPDATE, "parcel is at the delivery depot", depotUpdate))
        assertEquals("Parcel is at the delivery depot", AiPrompts.parseShortening(ShortKind.UPDATE, "Update: Parcel is at the delivery depot\n", depotUpdate))
        // Echoing the prompt's "source -> short" layout still gives the short part.
        assertEquals("Finish Dishwasher Cleaner", AiPrompts.parseShortening(ShortKind.NAME, "$longName -> Finish Dishwasher Cleaner", longName))
    }

    @Test fun shorteningRejectsInventedOrUnhelpfulAnswers() {
        // A word the source doesn't have (here the prompt's example) could be a made-up status or place.
        assertNull(AiPrompts.parseShortening(ShortKind.UPDATE, "Parcel is at the delivery depot", "Your parcel has been delivered to your safe place"))
        assertNull(AiPrompts.parseShortening(ShortKind.NAME, "Sony headphones", longName))
        // Not shorter, too long, empty or a placeholder.
        assertNull(AiPrompts.parseShortening(ShortKind.NAME, longName, longName))
        assertNull(AiPrompts.parseShortening(ShortKind.UPDATE, depotUpdate.removePrefix("Your "), depotUpdate))
        assertNull(AiPrompts.parseShortening(ShortKind.NAME, "", longName))
        assertNull(AiPrompts.parseShortening(ShortKind.NAME, "N/A", longName))
        assertNull(AiPrompts.parseShortening(ShortKind.NAME, "```\n```", longName))
    }

    @Test fun shorteningKeepsANegation() {
        val missed = "We were not able to deliver your parcel today and will try again tomorrow"
        assertNull(AiPrompts.parseShortening(ShortKind.UPDATE, "Parcel will deliver today", missed))
        assertEquals("Not able to deliver today", AiPrompts.parseShortening(ShortKind.UPDATE, "Not able to deliver today", missed))
    }

    @Test fun shorteningMatchesPossessivesAndPlurals() {
        assertEquals(
            "Parcel arrived at Bristol depot",
            AiPrompts.parseShortening(ShortKind.UPDATE, "Parcel arrived at Bristol depot", "Your parcel's arrived at Bristol depot"),
        )
        assertEquals(
            "Items dispatched from Leeds",
            AiPrompts.parseShortening(ShortKind.UPDATE, "Items dispatched from Leeds", "Your item was dispatched from our Leeds hub today"),
        )
        // Status and date words are never free: they could change what the update says.
        assertNull(AiPrompts.parseShortening(ShortKind.UPDATE, "Parcel delivered today", "Your parcel is at the depot in Leeds"))
        assertNull(AiPrompts.parseShortening(ShortKind.UPDATE, "Parcel out for delivery", "Your parcel is at the depot in Leeds"))
    }

    @Test fun shorteningMayRewordAPlainNegation() {
        val noAnswer = "We were unable to deliver your parcel as there was no answer"
        // "unable" in the update, "failed" in the answer.
        assertEquals("Failed to deliver parcel", AiPrompts.parseShortening(ShortKind.UPDATE, "Failed to deliver parcel", noAnswer))
        // A negation that names a different status can't be swapped in.
        assertNull(AiPrompts.parseShortening(ShortKind.UPDATE, "Parcel returned", "Your parcel could not be delivered today"))
        // Dropping the negation is still refused.
        assertNull(AiPrompts.parseShortening(ShortKind.UPDATE, "Deliver your parcel", noAnswer))
    }

    @Test fun productNamesNeedNotKeepANegation() {
        val fryer = "Ninja Air Fryer MAX PRO, 6.2L, Uses No Oil, Large Family Size, Digital, Black, AF180UK"
        assertEquals("Ninja Air Fryer", AiPrompts.parseShortening(ShortKind.NAME, "Ninja Air Fryer", fryer))
    }

    @Test fun hubLocationParsing() {
        assertEquals("Croydon, United Kingdom", AiPrompts.parseHubLocation("Croydon, United Kingdom", "CROYDON AMC"))
        assertEquals("Slough, United Kingdom", AiPrompts.parseHubLocation("\"Slough, United Kingdom.\"\nIt is near Heathrow.", "LANGLEY HWDC"))
        assertEquals("Slough, UK", AiPrompts.parseHubLocation("Answer: Slough, UK", "LANGLEY HWDC"))
        assertNull(AiPrompts.parseHubLocation("UNKNOWN", "XYZ"))
        assertNull(AiPrompts.parseHubLocation("Unknown location", "XYZ"))
        assertNull(AiPrompts.parseHubLocation("", "XYZ"))
        assertNull(AiPrompts.parseHubLocation("LANGLEY HWDC", "LANGLEY HWDC")) // just an echo
        assertNull(AiPrompts.parseHubLocation("KOELNBONN, Germany", "KOELNBONN")) // an echo with a country
        assertNull(AiPrompts.parseHubLocation("Langley-HWDC, UK", "LANGLEY HWDC"))
        assertEquals("Cologne, Germany", AiPrompts.parseHubLocation("Cologne, Germany", "KOELNBONN"))
        assertNull(AiPrompts.parseHubLocation("{\"city\": \"Slough\"}", "LANGLEY HWDC"))
        assertNull(AiPrompts.parseHubLocation("12345", "LANGLEY HWDC"))
        assertNull(AiPrompts.parseHubLocation("A".repeat(200), "LANGLEY HWDC"))
    }

    @Test fun promptsCarryTheInput() {
        val p = AiPrompts.extraction(dispatchEmail, carriers)
        assertTrue(p.contains("rm = Royal Mail"))
        assertFalse(p.contains("ups = UPS")) // only carriers named in the text or matching the number
        assertTrue(p.endsWith(dispatchEmail))
        assertTrue(AiPrompts.shortening(ShortKind.NAME, longName).endsWith("Title: $longName"))
        assertTrue(AiPrompts.shortening(ShortKind.UPDATE, depotUpdate).endsWith("Update: $depotUpdate"))
        val h = AiPrompts.hubLocation("LANGLEY HWDC", listOf("Bristol", "LANGLEY HWDC", ""))
        assertTrue(h.contains("\"LANGLEY HWDC\""))
        assertTrue(h.contains("Bristol"))
    }

    @Test fun messageHeuristic() {
        assertTrue(AiPrompts.looksLikeMessage(dispatchEmail))
        assertFalse(AiPrompts.looksLikeMessage("AB123456789GB"))
        assertFalse(AiPrompts.looksLikeMessage("1Z999AA10123456784 thanks"))
    }

    @Test
    fun placeInUpdateAnswerMustNameATownFromTheUpdate() {
        val text = "Handed to our partner in Leipzig for onward delivery"
        assertTrue(AiPrompts.placeInUpdate(text).contains(text))
        assertEquals("Leipzig, Germany", AiPrompts.parsePlaceInUpdate("Leipzig, Germany", text))
        assertEquals("Leipzig, Germany", AiPrompts.parsePlaceInUpdate("Answer: \"Leipzig, Germany.\"\nIt's in Saxony.", text))
        // Capitals and spacing don't matter for the check.
        assertEquals("Milton Keynes, United Kingdom", AiPrompts.parsePlaceInUpdate("Milton Keynes, United Kingdom", "ARRIVED MILTONKEYNES SORT"))
        // A town that isn't in the update is made up, so it's refused.
        assertNull(AiPrompts.parsePlaceInUpdate("Berlin, Germany", text))
        assertNull(AiPrompts.parsePlaceInUpdate("NONE", text))
        assertNull(AiPrompts.parsePlaceInUpdate("none", text))
        assertNull(AiPrompts.parsePlaceInUpdate("Unknown", text))
        assertNull(AiPrompts.parsePlaceInUpdate("", text))
        assertNull(AiPrompts.parsePlaceInUpdate("{\"city\": \"Leipzig\"}", text))
        // Too short to be sure it's the town and not part of another word.
        assertNull(AiPrompts.parsePlaceInUpdate("Le, France", text))
    }
}
