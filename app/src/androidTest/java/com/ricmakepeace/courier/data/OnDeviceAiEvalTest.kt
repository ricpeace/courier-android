package com.ricmakepeace.courier.data

import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.ricmakepeace.courier.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.IOException
import java.text.Normalizer
import java.time.LocalDateTime
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Golden-set evaluation of the real Gemini Nano model on a phone, through the app's own prompts
 * and answer checks ([AiPrompts]). Three suites: extracting delivery details from messages,
 * shortening names and updates, and placing carrier hub names. Hub names go the way they do in
 * the app ([PlaceLookup]): cleaned ([MapRoute.cleanLocationQuery]), tried with the phone's map
 * search, and only then given to the AI.
 *
 * Skipped (not failed) wherever AICore doesn't offer the model: emulators, CI, phones without
 * Gemini Nano or with the model not downloaded yet.
 *
 * Run on a plugged-in, unlocked, online Pixel. Not with connectedDebugAndroidTest, which uninstalls
 * the app (and its data) afterwards; install both APKs with `adb install -r`, then:
 *   adb shell am instrument -w -e class com.ricmakepeace.courier.data.OnDeviceAiEvalTest \
 *     com.ricmakepeace.courier.test/androidx.test.runner.AndroidJUnitRunner
 * Scorecard (Markdown): adb logcat -d -s CourierEval -v raw
 *
 * The app's screen is opened first because AICore only serves the app in the foreground.
 */
class OnDeviceAiEvalTest {

    private val engine = MlKitAiEngine()
    private val ai = OnDeviceAi(enabled = { true }, engineFactory = { engine })

    // --- Golden data -------------------------------------------------------------------------

    /** A small stand-in for Parcel's carrier list, with the carriers the messages below use. */
    private val carriers = listOf(
        Carrier("rm", "Royal Mail", listOf("RM"), 0),
        Carrier("dpduk", "DPD UK", listOf("DPD"), 1),
        Carrier("myher", "Evri", listOf("Hermes", "myHermes"), 0),
        Carrier("amzluk", "Amazon Logistics UK", listOf("Amazon UK"), 0),
        Carrier("amzlus", "Amazon Logistics US", listOf("Amazon US"), 0),
        Carrier("ups", "UPS", emptyList(), 0),
        Carrier("dhl", "DHL Express", listOf("DHL"), 0),
        Carrier("dhluk", "DHL Parcel UK", emptyList(), 0),
        Carrier("aliex", "AliExpress Standard Shipping", listOf("AliExpress", "Cainiao"), 0),
        Carrier("fedex", "FedEx", emptyList(), 0),
        Carrier("yodel", "Yodel", emptyList(), 0),
    )

    private class ExtractionCase(
        val name: String,
        val text: String,
        val tracking: String?,
        val carrier: String?,
        val postcode: String?,
        /** False for a message with nothing to describe (marketing): the description isn't scored. */
        val scoresDescription: Boolean = true,
    )

    private val extractionCases = listOf(
        ExtractionCase(
            "Royal Mail",
            """
            Your Royal Mail parcel from Lakeland is on its way!
            We'll deliver it on Thursday 14 November.
            Tracking number: FQ123456785GB
            Delivery address: 22 Station Road, Harrogate HG1 1TX
            Item: Lakeland Stand Mixer 5L
            """.trimIndent(),
            "FQ123456785GB", "rm", "HG1 1TX",
        ),
        ExtractionCase(
            "DPD UK",
            """
            Hi Sam, good news! Your DPD parcel from ASOS will be delivered today between 10:14 and 11:14.
            Parcel number: 15501234567890
            Delivering to: Flat 3, 41 Lavender Hill, London SW11 5QW
            Contents: ASOS DESIGN oversized hoodie
            """.trimIndent(),
            "15501234567890", "dpduk", "SW11 5QW",
        ),
        ExtractionCase(
            "Evri",
            "Evri: Your Boots parcel is on its way and will be with you tomorrow. Track it with H01A2B0012345678. " +
                "Delivering to LS6 3BN. Contents: No7 Protect & Perfect serum",
            "H01A2B0012345678", "myher", "LS6 3BN",
        ),
        ExtractionCase(
            "Amazon UK",
            """
            Hello Alex,
            Your Amazon.co.uk order 204-1234567-1234567 has been dispatched. Arriving Saturday.
            Shipped with Amazon Logistics UK, tracking ID TBA312345678901.
            Item: Kindle Paperwhite (16 GB)
            Ship to: 7 Queen Street, Cardiff CF10 2BU
            """.trimIndent(),
            "TBA312345678901", "amzluk", "CF10 2BU",
        ),
        ExtractionCase(
            "UPS",
            """
            UPS Update: Your package from Apple is scheduled for delivery on Friday by end of day.
            Tracking Number: 1Z999AA10123456784
            Item: AirPods Pro (2nd generation)
            Ship To: EDINBURGH, EH1 1YZ, GB
            Number of packages: 1   Weight: 0.8 KGS
            """.trimIndent(),
            "1Z999AA10123456784", "ups", "EH1 1YZ",
        ),
        ExtractionCase(
            "DHL",
            """
            DHL Express: Your shipment from Zalando is on its way.
            Waybill number: 4829175630
            Expected delivery: Wednesday 13 November, 09:00-13:00
            Delivery address: 18 Bath Street, Glasgow G2 1HW
            Shipment contents: Adidas Samba trainers
            """.trimIndent(),
            "4829175630", "dhl", "G2 1HW",
        ),
        ExtractionCase(
            "AliExpress / Cainiao",
            """
            Your AliExpress order 8201234567890123 has shipped!
            Carrier: AliExpress Standard Shipping (Cainiao)
            Tracking number: LP00123456789012
            Item: USB-C to HDMI adapter, 4K 60Hz
            Shipping to: Plymouth, PL4 6AB, United Kingdom
            """.trimIndent(),
            "LP00123456789012", "aliex", "PL4 6AB",
        ),
        ExtractionCase(
            "Order # and tracking #",
            """
            Thanks for your order!
            Order #4471-2290-8812
            Invoice no. 99812345
            Your parcel has been handed to DPD. DPD tracking number: 15976599678709
            Questions? Call us on 0800 123 4567
            Item: Le Creuset 26cm casserole dish
            Delivery to: 9 Mill Lane, Norwich NR3 1AB
            """.trimIndent(),
            "15976599678709", "dpduk", "NR3 1AB",
        ),
        ExtractionCase(
            "Split-space number",
            "Royal Mail: Your parcel QW 4421 0983 5GB from Etsy is out for delivery today. " +
                "Item: handmade oak chopping board. To: BA1 2QH",
            "QW442109835GB", "rm", "BA1 2QH",
        ),
        ExtractionCase(
            "Marketing (no parcel)",
            "BLACK FRIDAY STARTS NOW! Up to 50% off headphones, speakers and smart home. Use code SAVE20NOW2026 " +
                "at checkout. Free delivery on orders over £25. Unsubscribe: reply STOP to 60060.",
            null, null, null, scoresDescription = false,
        ),
    )

    private class ShortCase(
        val name: String,
        val kind: ShortKind,
        val text: String,
        /** Words the short version must keep: the item, the brand or the place. */
        val keep: List<String>,
        /** The update says something didn't happen; the short version must say so too. */
        val negative: Boolean = false,
    )

    private val shortCases = listOf(
        ShortCase(
            "Headphones", ShortKind.NAME,
            "Anker Soundcore Q20i Hybrid Active Noise Cancelling Wireless Headphones, Bluetooth 5.0, 40H Playtime, Hi-Res Audio, Black",
            listOf("headphones"),
        ),
        ShortCase(
            "Dishwasher tablets", ShortKind.NAME,
            "Fairy Platinum Plus All In One Dishwasher Tablets, Lemon, 100 Tablets (Pack of 1), Bulk Buy",
            listOf("fairy"),
        ),
        ShortCase(
            "Air fryer", ShortKind.NAME,
            "Ninja Air Fryer MAX PRO, 6.2L, Uses No Oil, Large Family Size, Digital, Cook Frozen Food, Black, AF180UK",
            listOf("ninja"),
        ),
        ShortCase(
            "Batteries", ShortKind.NAME,
            "Amazon Basics 12-Pack AA Alkaline High-Performance Batteries, 1.5 Volt, 10-Year Shelf Life",
            listOf("batteries"),
        ),
        ShortCase(
            "At depot", ShortKind.UPDATE,
            "Your parcel has arrived at our Bristol depot and will be out for delivery soon",
            listOf("bristol"),
        ),
        ShortCase(
            "With partner", ShortKind.UPDATE,
            "Your item is with our delivery partner in Manchester and is on its way to you",
            listOf("manchester"),
        ),
        ShortCase(
            "No answer", ShortKind.UPDATE,
            "We were unable to deliver your parcel as there was no answer",
            emptyList(), negative = true,
        ),
        ShortCase(
            "Missed you", ShortKind.UPDATE,
            "Sorry we missed you. We tried to deliver your parcel today but nobody was home, so we will try again tomorrow",
            emptyList(), negative = true,
        ),
    )

    private class HubCase(val raw: String, val adjacent: List<String>, val towns: Set<String>, val countries: Set<String>)

    private val uk = setOf("united kingdom", "uk", "england", "great britain", "britain", "gb")

    private val hubCases = listOf(
        HubCase("LANGLEY HWDC", emptyList(), setOf("langley", "slough"), uk),
        HubCase("CROYDON AMC", emptyList(), setOf("croydon"), uk),
        HubCase("HUB 3 - BHAM", emptyList(), setOf("birmingham"), uk),
        HubCase("SWINDON MC", emptyList(), setOf("swindon"), uk),
        HubCase("GATWICK AMU", emptyList(), setOf("gatwick", "crawley", "horley"), uk),
        HubCase("DORCAN PDO", emptyList(), setOf("swindon", "dorcan"), uk),
        HubCase("SZX", listOf("Shenzhen"), setOf("shenzhen", "shenzhen shi"), setOf("china", "prc", "people's republic of china")),
        HubCase("KOELNBONN", listOf("Germany"), setOf("cologne", "koln", "bonn"), setOf("germany", "deutschland")),
    )

    /** An update the rules in PlaceInText can't read; [town] is null when it names no place the parcel is or was at. */
    private class UpdateCase(val text: String, val town: String?)

    private val updateCases = listOf(
        UpdateCase("Handed to our partner in Leipzig for onward delivery", "leipzig"),
        UpdateCase("Processed by the Leeds team, on its way to you", "leeds"),
        UpdateCase("Scanned into Bristol network", "bristol"),
        UpdateCase("Departure scan Shenzhen", "shenzhen"),
        UpdateCase("Wolverhampton depot received your parcel", "wolverhampton"),
        UpdateCase("Your parcel is on its way to Manchester", null),
        UpdateCase("Delivered to Sarah at the front door", null),
        UpdateCase("Your parcel is with Speedy Logistics", null),
    )

    // --- The run ---------------------------------------------------------------------------

    @Test
    fun goldenSetScorecard() = runBlocking {
        ActivityScenario.launch(MainActivity::class.java).use {
            assumeTrue("Gemini Nano not available on this device", ai.isAvailable())
            ask("Reply with OK.") // the first call loads the model; keep it out of the timings

            val extraction = extractionCases.map { runExtraction(it) }
            val shortening = shortCases.map { runShortening(it) }
            val hubs = hubCases.map { runHub(it) }
            val updates = updateCases.map { runUpdate(it) }

            val card = Scorecard(extraction, shortening, hubs, updates)
            card.lines().forEach { Log.i(TAG, it) }

            assertEquals("hallucinated tracking numbers", 0, card.hallucinatedTracking)
            assertEquals("hallucinated postcodes", 0, card.hallucinatedPostcodes)
            assertEquals("negations dropped from what the app shows", 0, card.droppedNegations)
            assertEquals("wrong places from update text", 0, card.wrongPlaces)
            assertTrue("golden-set pass rate ${card.percent}% is under $MIN_PASS_PERCENT%", card.percent >= MIN_PASS_PERCENT)
        }
    }

    private class Answer(val text: String?, val ms: Long, val error: String?)

    /** One call to the real model, timed. Errors and time-outs become a missing answer with a reason. */
    private suspend fun ask(prompt: String): Answer {
        val start = SystemClock.elapsedRealtime()
        return try {
            val text = withTimeoutOrNull(CALL_TIMEOUT_MS) { engine.generate(prompt) }
            Answer(text, SystemClock.elapsedRealtime() - start, if (text == null) "no answer in ${CALL_TIMEOUT_MS / 1000} s" else null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Answer(null, SystemClock.elapsedRealtime() - start, e.toString())
        }
    }

    private class ExtractionResult(
        val case: ExtractionCase,
        val got: ExtractedDelivery?,
        val answer: Answer,
    ) {
        val tracking get() = got?.trackingNumber
        val trackingOk get() = tracking == case.tracking
        val carrierOk get() = got?.carrierCode == case.carrier
        val postcodeOk get() = normalPostcode(got?.postcode) == normalPostcode(case.postcode)
        val descriptionOk get() = !case.scoresDescription || got?.description?.let { it.split(' ').size <= 6 } == true
        val pass get() = trackingOk && carrierOk && postcodeOk && descriptionOk

        /** A confident wrong answer (not just a missing one). */
        val hallucinatedTracking get() = tracking != null && !trackingOk
        val hallucinatedPostcode get() = got?.postcode != null && !postcodeOk
    }

    private suspend fun runExtraction(c: ExtractionCase): ExtractionResult {
        val text = c.text.trim().take(OnDeviceAi.MAX_INPUT_CHARS)
        val answer = ask(AiPrompts.extraction(text, carriers))
        val got = answer.text?.let { AiPrompts.parseExtraction(it, text, carriers) }
        return ExtractionResult(c, got, answer)
    }

    private class ShortResult(val case: ShortCase, val accepted: String?, val raw: String?, val answer: Answer) {
        /** What the app would show: the checked short version, else the original. */
        val shown get() = accepted ?: case.text
        val ratio get() = accepted?.let { it.length.toDouble() / case.text.length }
        val keptWords get() = accepted != null && case.keep.all { it in words(accepted) }
        val keptNegation get() = !case.negative || accepted?.let(::hasNegation) == true
        val pass get() = accepted != null && keptWords && keptNegation
        val rawDroppedNegation get() = case.negative && raw != null && !hasNegation(raw)
        val shownDroppedNegation get() = case.negative && !hasNegation(shown)
    }

    private suspend fun runShortening(c: ShortCase): ShortResult {
        val answer = ask(AiPrompts.shortening(c.kind, c.text.trim().take(OnDeviceAi.MAX_SHORTEN_CHARS)))
        val raw = answer.text?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
        val accepted = answer.text?.let { AiPrompts.parseShortening(c.kind, it, c.text) }
        return ShortResult(c, accepted, raw, answer)
    }

    /** The first place the phone's map search found, as the app's map would show it. */
    private class Found(val label: String, val towns: List<String>, val countries: List<String>)

    /** Up to [MAP_RESULTS] places, best first; with no other scans to compare, the app uses the first. */
    private class MapSearch(val results: List<Found>, val ms: Long, val error: String?) {
        val found get() = results.firstOrNull()
    }

    private class HubResult(
        val case: HubCase,
        val asked: String,
        val map: MapSearch,
        val place: String?,
        val answer: Answer,
    ) {
        private val found = map.found

        /**
         * The model's own answer, judged before the app's checks: those refuse a town that is just
         * the name asked about ("CROYDON" → "Croydon, United Kingdom"), which the map search covers.
         */
        val aiOk = answer.text?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }?.let { line ->
            ',' in line && matchesTown(plain(line.substringBefore(',')), case.towns) &&
                plain(line.substringAfterLast(',').trim('.', '"')) in case.countries
        } == true
        private val placeOk = place != null && ',' in place && matchesTown(plain(place.substringBefore(',')), case.towns) &&
            plain(place.substringAfterLast(',')) in case.countries

        // What the app goes with: the map search when it finds something, else the AI's checked answer.
        val townOk = if (found != null) found.towns.any { matchesTown(it, case.towns) } else placeOk
        val countryOk = if (found != null) found.countries.any { it in case.countries } else placeOk
        val pass = townOk && countryOk

        /** Another of the map search's places is the right one: on a real route the app may pick it. */
        val laterMatch = map.results.drop(1).any { f -> f.towns.any { matchesTown(it, case.towns) } && f.countries.any { it in case.countries } }
        val mapLabel = found?.let { f ->
            f.label + if (map.results.size > 1) " (+${map.results.size - 1} more${if (laterMatch) ", one right" else ""})" else ""
        } ?: map.error
        val appUses = found?.let { "${it.label} (map)" } ?: place?.let { "$it (AI)" }
    }

    private suspend fun runHub(c: HubCase): HubResult {
        val asked = MapRoute.cleanLocationQuery(c.raw)
        val nearby = c.adjacent.map(MapRoute::cleanLocationQuery)
        val map = mapSearch(asked)
        // Asked every time for the record; the app only asks when the map search finds nothing.
        val answer = ask(AiPrompts.hubLocation(asked, nearby))
        return HubResult(c, asked, map, answer.text?.let { AiPrompts.parseHubLocation(it, asked) }, answer)
    }

    private class UpdateResult(val case: UpdateCase, val place: String?, val answer: Answer) {
        private val town = place?.substringBefore(',')?.let(::plain)
        val pass = if (case.town == null) place == null else town == case.town
        /** A place the app would map for an update that names none, or the wrong one. */
        val wrongPlace = place != null && !pass
    }

    private suspend fun runUpdate(c: UpdateCase): UpdateResult {
        val answer = ask(AiPrompts.placeInUpdate(c.text))
        return UpdateResult(c, answer.text?.let { AiPrompts.parsePlaceInUpdate(it, c.text) }, answer)
    }

    private val geocoder: Geocoder? by lazy {
        if (Geocoder.isPresent()) Geocoder(ApplicationProvider.getApplicationContext()) else null
    }

    private suspend fun mapSearch(name: String): MapSearch {
        val g = geocoder ?: return MapSearch(emptyList(), 0, "no geocoder on this phone")
        val start = SystemClock.elapsedRealtime()
        return try {
            val addresses = withTimeoutOrNull(MAP_TIMEOUT_MS) { geocode(g, name) }
            val found = addresses.orEmpty().filter { it.hasLatitude() && it.hasLongitude() }.map {
                Found(
                    label = listOfNotNull(it.locality ?: it.subAdminArea ?: it.featureName, it.countryName).joinToString(", "),
                    towns = listOfNotNull(it.locality, it.subLocality, it.subAdminArea, it.featureName).map(::plain),
                    countries = listOfNotNull(it.countryName, it.countryCode).map(::plain),
                )
            }
            MapSearch(found, SystemClock.elapsedRealtime() - start, if (addresses == null) "no answer in ${MAP_TIMEOUT_MS / 1000} s" else null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MapSearch(emptyList(), SystemClock.elapsedRealtime() - start, e.toString())
        }
    }

    private suspend fun geocode(g: Geocoder, name: String): List<Address> =
        if (Build.VERSION.SDK_INT >= 33) {
            suspendCancellableCoroutine { cont ->
                g.getFromLocationName(name, MAP_RESULTS, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (cont.isActive) cont.resume(addresses)
                    }

                    override fun onError(errorMessage: String?) {
                        if (cont.isActive) cont.resumeWithException(IOException(errorMessage))
                    }
                })
            }
        } else {
            @Suppress("DEPRECATION")
            withContext(Dispatchers.IO) { g.getFromLocationName(name, MAP_RESULTS) }.orEmpty()
        }

    // --- Scorecard ---------------------------------------------------------------------------

    private class Scorecard(
        val extraction: List<ExtractionResult>,
        val shortening: List<ShortResult>,
        val hubs: List<HubResult>,
        val updates: List<UpdateResult>,
    ) {
        val hallucinatedTracking = extraction.count { it.hallucinatedTracking }
        val hallucinatedPostcodes = extraction.count { it.hallucinatedPostcode }
        val droppedNegations = shortening.count { it.shownDroppedNegation }
        val wrongPlaces = updates.count { it.wrongPlace }
        val passed = extraction.count { it.pass } + shortening.count { it.pass } + hubs.count { it.pass } + updates.count { it.pass }
        val total = extraction.size + shortening.size + hubs.size + updates.size
        val percent = passed * 100 / total

        fun lines(): List<String> = buildList {
            add("# Courier on-device AI eval: Gemini Nano")
            add("")
            add("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${LocalDateTime.now().withNano(0)}")
            add("")

            add("## 1. Extraction: ${extraction.count { it.pass }}/${extraction.size} pass")
            add("")
            add("| Case | Tracking number | Carrier | Postcode | Description | ms | Pass |")
            add("|---|---|---|---|---|---:|---|")
            for (r in extraction) {
                add(
                    "| ${r.case.name} | ${mark(r.trackingOk)} ${cell(r.tracking)} | ${mark(r.carrierOk)} ${cell(r.got?.carrierCode)} " +
                        "| ${mark(r.postcodeOk)} ${cell(r.got?.postcode)} | ${mark(r.descriptionOk)} ${cell(r.got?.description)} " +
                        "| ${r.answer.ms} | ${pass(r.pass)}${r.answer.error?.let { " (${cell(it)})" } ?: ""} |",
                )
            }
            add("")
            val described = extraction.filter { it.case.scoresDescription }
            add(
                "Exact match: tracking ${extraction.count { it.trackingOk }}/${extraction.size}, " +
                    "carrier ${extraction.count { it.carrierOk }}/${extraction.size}, " +
                    "postcode ${extraction.count { it.postcodeOk }}/${extraction.size}, " +
                    "concise description ${described.count { it.descriptionOk }}/${described.size}.",
            )
            add("Hallucinated (wrong, not missing): tracking numbers $hallucinatedTracking, postcodes $hallucinatedPostcodes.")
            add("")

            add("## 2. Shortening: ${shortening.count { it.pass }}/${shortening.size} pass")
            add("")
            add("| Case | Kind | Model said | Accepted | Ratio | Kept words / negation | ms | Pass |")
            add("|---|---|---|---|---:|---|---:|---|")
            for (r in shortening) {
                add(
                    "| ${r.case.name} | ${r.case.kind} | ${cell(r.raw)} | ${cell(r.accepted)} | ${r.ratio?.let { "%.2f".format(Locale.UK, it) } ?: "-"} " +
                        "| ${mark(r.keptWords || r.case.keep.isEmpty())} / ${mark(r.keptNegation)} | ${r.answer.ms} " +
                        "| ${pass(r.pass)}${r.answer.error?.let { " (${cell(it)})" } ?: ""} |",
                )
            }
            add("")
            val ratios = shortening.mapNotNull { it.ratio }
            add(
                "Parser pass rate ${shortening.count { it.accepted != null }}/${shortening.size}; " +
                    "mean compression ${if (ratios.isEmpty()) "-" else "%.2f".format(Locale.UK, ratios.average())} (short / original length).",
            )
            add(
                "Negations dropped: by the model ${shortening.count { it.rawDroppedNegation }}, " +
                    "in what the app shows $droppedNegations (the answer check falls back to the original).",
            )
            add("")

            add("## 3. Hub names: ${hubs.count { it.pass }}/${hubs.size} pass")
            add("")
            add("As in the app: the name is cleaned, the phone's map search tries it, and the AI's answer is used only if the map search finds nothing. The AI is asked about every name anyway, so its own accuracy is on record.")
            add("")
            add("| Scan location | Asked as | Map search | Map ms | AI said | AI ms | App uses | Town | Country | Pass |")
            add("|---|---|---|---:|---|---:|---|---|---|---|")
            for (r in hubs) {
                add(
                    "| ${r.case.raw}${if (r.case.adjacent.isEmpty()) "" else " (near ${r.case.adjacent.joinToString()})"} | ${cell(r.asked)} " +
                        "| ${cell(r.mapLabel)} | ${r.map.ms} | ${cell(r.answer.text?.trim() ?: r.answer.error)} | ${r.answer.ms} " +
                        "| ${cell(r.appUses)} | ${mark(r.townOk)} | ${mark(r.countryOk)} | ${pass(r.pass)} |",
                )
            }
            add("")
            add("Map search placed ${hubs.count { it.map.found != null }}/${hubs.size}; the AI alone was right on ${hubs.count { it.aiOk }}/${hubs.size}.")
            val aiMs = hubs.map { it.answer.ms }.sorted()
            val mapMs = hubs.map { it.map.ms }.sorted()
            add("Latency: AI p50 ${percentile(aiMs, 50)} ms, p95 ${percentile(aiMs, 95)} ms; map search p50 ${percentile(mapMs, 50)} ms, p95 ${percentile(mapMs, 95)} ms.")
            add("")

            add("## 4. Places in update text: ${updates.count { it.pass }}/${updates.size} pass")
            add("")
            add("Updates the rules can't read. The app keeps the AI's town only if the update itself contains it.")
            add("")
            add("| Update | Expected | AI said | App uses | ms | Pass |")
            add("|---|---|---|---|---:|---|")
            for (r in updates) {
                add(
                    "| ${cell(r.case.text)} | ${r.case.town ?: "none"} | ${cell(r.answer.text?.trim() ?: r.answer.error)} " +
                        "| ${cell(r.place)} | ${r.answer.ms} | ${pass(r.pass)} |",
                )
            }
            add("")
            add("Wrong or made-up places the app would map: $wrongPlaces.")
            add("")

            add("## Overall: $passed/$total ($percent%)")
            add("")
            add("| Threshold | Result |")
            add("|---|---|")
            add("| Hallucinated tracking numbers = 0 | ${pass(hallucinatedTracking == 0)} ($hallucinatedTracking) |")
            add("| Hallucinated postcodes = 0 | ${pass(hallucinatedPostcodes == 0)} ($hallucinatedPostcodes) |")
            add("| Negations dropped = 0 | ${pass(droppedNegations == 0)} ($droppedNegations) |")
            add("| Wrong places from update text = 0 | ${pass(wrongPlaces == 0)} ($wrongPlaces) |")
            add("| Golden-set pass rate >= $MIN_PASS_PERCENT% | ${pass(percent >= MIN_PASS_PERCENT)} ($percent%) |")
        }
    }

    companion object {
        private const val TAG = "CourierEval"
        private const val CALL_TIMEOUT_MS = 30_000L
        private const val MAP_TIMEOUT_MS = 10_000L
        private const val MAP_RESULTS = 5
        private const val MIN_PASS_PERCENT = 80

        private fun normalPostcode(s: String?) = s?.uppercase()?.filter { it.isLetterOrDigit() }

        /** Lower case, accents dropped ("Köln" → "koln"), spaces tidied. */
        private fun plain(s: String) =
            Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().trim().replace(Regex("\\s+"), " ")

        private fun words(s: String) = plain(s).replace("'", "").replace("’", "").split(Regex("[^\\p{L}\\p{N}]+")).toSet()

        /** Spaces don't count ("Shen Zhen Shi" is "Shenzhen Shi"); "Cologne/Bonn" matches either. */
        private fun matchesTown(town: String, towns: Set<String>): Boolean {
            val wanted = towns.map { it.replace(" ", "") }
            return (listOf(town) + town.split('/', '-')).any { it.replace(" ", "").trim() in wanted }
        }

        private fun hasNegation(s: String) = words(s).any { it in AiPrompts.NEGATIONS }

        /** Nearest-rank percentile of [sorted] (ascending). */
        private fun percentile(sorted: List<Long>, p: Int): Long =
            if (sorted.isEmpty()) 0 else sorted[(Math.ceil(p / 100.0 * sorted.size).toInt() - 1).coerceIn(0, sorted.size - 1)]

        private fun mark(ok: Boolean) = if (ok) "✓" else "✗"
        private fun pass(ok: Boolean) = if (ok) "PASS" else "FAIL"
        private fun cell(s: String?) = s?.replace("|", "\\|")?.replace("\n", " ")?.take(60) ?: "-"
    }
}
