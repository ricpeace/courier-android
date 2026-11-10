package com.ricmakepeace.courier.data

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

    /** [guess], limited to carriers Parcel currently supports. */
    fun guess(tracking: String, carriers: List<Carrier>): List<Carrier> {
        val byCode = carriers.associateBy { it.code }
        return guess(tracking).mapNotNull { byCode[it] }
    }
}
