package com.ricmakepeace.courier.data

/** A tracking number found in some text, with the carrier it most likely belongs to (null if unsure). */
data class TrackingMatch(val trackingNumber: String, val carrierCode: String?)

/**
 * Guesses the carrier from the shape of a tracking number, like Parcel's desktop app. Only a
 * suggestion: the Add screen pre-selects the best guess and the user can always pick another.
 * Codes are Parcel's (see supported_carriers.json). Leans UK where a format is shared.
 */
object CarrierDetector {

    private class Rule(val pattern: Regex, vararg val codes: String)

    /** Universal Postal Union (S10) numbers, e.g. "AB123456789GB": the last two letters name the country. */
    private val S10 = Regex("^([A-Z])[A-Z]\\d{9}([A-Z]{2})$")
    private val POSTS = mapOf(
        "GB" to "rm", "US" to "usps", "CN" to "china", "DE" to "dp", "NL" to "tntp", "FR" to "lp",
        "IE" to "anpost", "AU" to "au", "CA" to "cp", "JP" to "jp", "CH" to "swiss", "AT" to "at",
    )

    private val RULES = listOf(
        Rule(Regex("^1Z[0-9A-Z]{16}$"), "ups"),
        Rule(Regex("^TBA\\d{12}$"), "amzluk", "amzlus"),
        Rule(Regex("^9[1-5]\\d{20}(\\d{4})?$"), "usps"),
        Rule(Regex("^JJD\\d{10,}$"), "dhl", "dp"),
        Rule(Regex("^JD\\d{18}$"), "dhl", "dhluk"),
        Rule(Regex("^JD\\d{16}$"), "yodel", "dhluk"),
        Rule(Regex("^H[0-9A-Z]{15}$"), "myher"),
        Rule(Regex("^LP\\d{14}$"), "aliex"),
        Rule(Regex("^YT\\d{16}$"), "yun"),
        Rule(Regex("^\\d{10}$"), "dhl"),
        Rule(Regex("^\\d{14}$"), "dpduk"),
        Rule(Regex("^\\d{15}$"), "dpduk", "fedex"),
        Rule(Regex("^\\d{12}$"), "fedex"),
        // A GS1 SSCC with DHL's company prefix (DHL Paket labels): before the generic 20-digit rule.
        Rule(Regex("^00340434\\d{12}$"), "dhl", "dp"),
        Rule(Regex("^\\d{20}$|^\\d{22}$"), "fedex"),
    )

    /** Likely carrier codes for [tracking], best first; empty when the format isn't recognised. */
    fun guess(tracking: String): List<String> {
        val t = tracking.uppercase().filter { it.isLetterOrDigit() }
        if (t.length < 8) return emptyList()
        val codes = LinkedHashSet<String>()
        S10.matchEntire(t)?.let { m ->
            val (service, country) = m.destructured
            // An "E…" number from China is EMS rather than ordinary China Post.
            if (country == "CN" && service == "E") codes += "cems"
            POSTS[country]?.let { codes += it }
        }
        for (rule in RULES) if (rule.pattern.matches(t)) codes += rule.codes
        return codes.toList()
    }

    /** [tracking] as carriers want it: they print it in groups ("VJ 6854 9628 9GB"), but the spaces aren't part of it. */
    fun withoutSpaces(tracking: String): String = tracking.filterNot { it.isWhitespace() || it == '\u00A0' }

    /** [guess], limited to carriers Parcel currently supports. */
    fun guess(tracking: String, carriers: List<Carrier>): List<Carrier> {
        val byCode = carriers.associateBy { it.code }
        return guess(tracking).mapNotNull { byCode[it] }
    }

    private const val MAX_SCAN = 10_000
    private val WORD = Regex("[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*")
    private val HINTS = listOf("track", "consignment", "parcel", "shipment", "barcode")
    private val LONE_TOKEN = Regex("^[A-Z0-9]{8,40}$")
    private const val MAX_GROUPS = 6
    private class Candidate(val number: String, val position: Int, val groups: Int, val score: Int)

    /**
     * Finds a tracking number in shared or copied text, such as a dispatch email, a text message
     * or a tracking link. Numbers in a format with letters (AB123456789GB, 1Z…, TBA…) beat
     * digits-only ones, which are easily order or phone numbers; a number just after a word like
     * "tracking" gets a boost; ties go to the first, then to the one joining the fewest groups, so
     * a number isn't stretched into the words or digits after it. Groups split by spaces
     * ("AB 1234 5678 9GB", or UPS's six "1Z 999 AA1 01 2345 6784") are joined. If no known format turns up, text that is just one code (letters and digits,
     * maybe dashes, 8–40 long, no spaces) is taken as the number with no carrier.
     *
     * The carrier is one Parcel supports when [carriers] is known, preferring one named in the text.
     */
    fun extractFromText(text: String, carriers: List<Carrier> = emptyList()): TrackingMatch? {
        val sample = text.take(MAX_SCAN)
        val words = WORD.findAll(sample).map { it.value.replace("-", "").uppercase() }.toList()
        val candidates = ArrayList<Candidate>()
        for (i in words.indices) {
            for (n in 1..MAX_GROUPS) {
                if (i + n > words.size) break
                val group = words.subList(i, i + n)
                if (n > 1 && group.any { it.length > 6 }) break
                val number = group.joinToString("")
                if (number.length > 40) break
                val codes = guess(number)
                if (codes.isEmpty()) continue
                val strong = number.any { it.isLetter() }
                // Joined digit groups are often phone numbers; only trust long ones.
                if (n > 1 && !strong && number.length < 14) continue
                val hinted = words.subList((i - 3).coerceAtLeast(0), i).any { w -> HINTS.any { w.lowercase().contains(it) } }
                candidates += Candidate(number, i, n, (if (strong) 2 else 0) + (if (hinted) 1 else 0))
            }
        }
        val best = candidates.maxWithOrNull(
            compareBy<Candidate> { it.score }.thenByDescending { it.position }.thenByDescending { it.groups },
        )
        if (best != null) return TrackingMatch(best.number, carrierFor(best.number, sample, carriers))

        val lone = sample.trim().replace("-", "").uppercase()
        return if (LONE_TOKEN.matches(lone) && lone.any { it.isDigit() }) TrackingMatch(lone, null) else null
    }

    private fun carrierFor(number: String, text: String, carriers: List<Carrier>): String? {
        val codes = guess(number)
        if (carriers.isEmpty()) return codes.firstOrNull()
        val supported = guess(number, carriers)
        val named = supported.firstOrNull { isNamedIn(text, it) }
        return (named ?: supported.firstOrNull())?.code
    }

    /** True when [text] names [carrier] (by name or another name) as a whole word or words. */
    fun isNamedIn(text: String, carrier: Carrier): Boolean =
        (listOf(carrier.name) + carrier.otherNames).any { mentions(text, it) }

    /**
     * True when [name] (3 or more letters) is in [text] as whole words, ignoring case: "UPS" is in
     * "sent with UPS" and "ups.com" but not in "upset" or "groups".
     */
    fun mentions(text: String, name: String): Boolean {
        val n = name.trim()
        if (n.length < 3) return false
        var i = text.indexOf(n, ignoreCase = true)
        while (i >= 0) {
            val end = i + n.length
            val startsWord = i == 0 || !text[i - 1].isLetterOrDigit()
            val endsWord = end == text.length || !text[end].isLetterOrDigit()
            if (startsWord && endsWord) return true
            i = text.indexOf(n, i + 1, ignoreCase = true)
        }
        return false
    }
}
