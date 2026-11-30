package com.ricmakepeace.courier.data

/**
 * Finds a place named in a carrier's update text, for updates that come without a location:
 * "Package in Romford delivery center awaiting transport…" → "Romford",
 * "Your parcel is at our Milton Keynes hub" → "Milton Keynes",
 * "Departed from facility in Leipzig, Germany" → "Leipzig, Germany".
 *
 * Only capitalised names count, and only where the wording says the parcel is or was there
 * ("at", "in", "from", "left", "reached"), never where it's heading ("on its way to our Hinckley hub").
 * Generic words, carrier names, dates and doorstep spots are dropped, so "Arrived at an Amazon
 * facility" or "Delivered At Front Door" find nothing. Rules over guesses: a missed place just
 * leaves the stop off the map, a wrong one puts it in the wrong town.
 */
object PlaceInText {

    private const val WORD = "\\p{Lu}[\\p{L}\\p{M}'’.\\-]*"
    /** One to five capitalised words; "Newcastle upon Tyne" and "Aix en Provence" style joins allowed. */
    private const val PLACE = "($WORD(?:(?:\\s+(?:upon|de|la|le|am|sur|del|di|en))?\\s+$WORD){0,4})"
    private const val COUNTRY = "(?:,\\s*($WORD(?:\\s+$WORD){0,2}))?"
    private const val FACILITY =
        "(?i:(?:(?:delivery|distribution|sorting|sort|processing|logistics|fulfil+ment|parcel|mail|service|" +
            "collection|regional|local|network|international|courier)\\s+){0,2}" +
            "(?:cent(?:er|re)|facility|hub|depot|station|office|warehouse|gateway|unit|site|terminal))\\b"

    private val patterns = listOf(
        // "Departed from facility in Leipzig, Germany", "Processed at sorting centre in Milton Keynes"
        Regex("(?i:\\b(?:facility|hub|depot|cent(?:er|re)|office|station|terminal|warehouse|airport|gateway)\\s+(?:in|at)\\s+)$PLACE$COUNTRY"),
        // "Package in Romford delivery center", "at our Milton Keynes hub", "ARRIVED AT LANGLEY DELIVERY OFFICE"
        Regex("(?i:\\b(?:at|in|from|through|left|reached)\\s+(?:(?:our|the|an?|your)\\s+)?(?:local\\s+)?)$PLACE\\s+$FACILITY"),
        // "Departed from Shenzhen", "Arrived in Frankfurt, Germany", "ARRIVED AT LANGLEY HWDC"
        Regex(
            "(?i:\\b(?:arrived|departed|left|dispatched|despatched|received|processed|cleared|scanned|sorted|" +
                "collected|delivered|held|landed)\\s+(?:at|in|from)\\s+(?:(?:our|the|an?)\\s+)?)$PLACE$COUNTRY",
        ),
        // "【Shenzhen】 Dispatched", "[Hong Kong] Departed"
        Regex("^\\s*[【\\[]\\s*([^】\\]]{2,40}?)\\s*[】\\]]"),
    )

    /** Carrier and shop names that look like places ("Royal Mail", "Post Office"), dropped first. */
    private val PHRASES = Regex("\\b(?:royal\\s+mail|post\\s+office|parcel\\s*force|parcel\\s+shop|pick\\s*up\\s+point)\\b", RegexOption.IGNORE_CASE)

    private val STOP = setOf(
        // Small words (all-capitals updates make these look like names)
        "a", "an", "and", "at", "by", "for", "from", "in", "of", "or", "our", "the", "to", "with", "your", "its", "it",
        // Carriers and shops
        "amazon", "dhl", "dpd", "evri", "hermes", "fedex", "gls", "inpost", "parcelforce", "royal", "ups", "usps", "yodel",
        "postnl", "ctt", "correos", "seur", "chronopost", "colissimo", "laposte", "bpost", "postnord", "aramex", "ontrac",
        "lasership", "tnt", "purolator", "canpost", "auspost",
        // Generic site and route words
        "carrier", "facility", "hub", "depot", "center", "centre", "office", "station", "warehouse", "gateway", "terminal",
        "unit", "site", "sort", "sorting", "delivery", "distribution", "processing", "logistics", "fulfilment",
        "fulfillment", "parcel", "package", "item", "shipment", "mail", "service", "collection", "regional", "local",
        "network", "international", "national", "courier", "destination", "origin", "country", "transit", "customs",
        "export", "import", "airport", "post", "locker", "shop", "store", "pickup", "point", "counter", "branch",
        "final", "next", "nearest", "partner", "agent",
        // Doorstep spots
        "front", "back", "door", "porch", "garage", "safe", "place", "mailbox", "letterbox", "reception", "neighbour",
        "neighbor", "residence", "address", "customer", "recipient", "household", "member", "person", "building",
        // Dates (update text shows dates as "Sun 22 Nov")
        "mon", "tue", "wed", "thu", "fri", "sat", "sun", "monday", "tuesday", "wednesday", "thursday", "friday",
        "saturday", "sunday", "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
        "today", "tomorrow", "yesterday",
    )

    /** The place [text] names, ready for [MapRoute.cleanLocationQuery], or null if it names none. */
    fun find(text: String): String? {
        // A known site with no town in its name ("Arrived at the North West Super Hub").
        KnownSites.townFor(text)?.let { return it }
        for (pattern in patterns) {
            for (match in pattern.findAll(text)) {
                val place = keepNames(match.groupValues[1]) ?: continue
                val country = match.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let(::keepNames)
                return if (country != null) "$place, $country" else place
            }
        }
        return null
    }

    /**
     * Whether [text] has a capitalised word that could be a name (not a carrier, site, date or
     * small word), so it's worth asking the on-device AI where it was when [find] found nothing.
     * The first word doesn't count unless the whole update is in capitals, as it's capitalised anyway.
     */
    fun mightNameAPlace(text: String): Boolean {
        val shouting = text.none(Char::isLowerCase)
        val words = PHRASES.replace(text, " ").split(Regex("[^\\p{L}'’-]+")).filter { it.isNotEmpty() }
        return words.withIndex().any { (i, word) ->
            (i > 0 || shouting) && word.first().isUpperCase() && word.length >= 3 &&
                word.trim('\'', '’', '-').lowercase() !in STOP
        }
    }

    /** [raw] without carrier names and generic words, or null if nothing that could be a place is left. */
    private fun keepNames(raw: String): String? {
        val words = PHRASES.replace(raw, " ").split(Regex("\\s+")).filter { word ->
            val bare = word.trim('.', '\'', '’', '-').lowercase()
            bare.isNotEmpty() && bare !in STOP && bare.any(Char::isLetter)
        }
        return words.joinToString(" ").takeIf { it.length >= 2 }
    }
}
