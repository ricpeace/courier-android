package com.ricmakepeace.courier.data

/**
 * Carrier sites whose names don't say which town they're in ("North West Super Hub"), so neither
 * the map search nor the on-device AI can place them. Each maps to its town, as a query the
 * geocoder can't get wrong. Add one only with a source for where it is.
 */
object KnownSites {

    private const val UK = ", United Kingdom"

    private val sites = listOf(
        // Royal Mail's parcel Super Hubs: Warrington opened June 2022, Daventry 2023
        // (Royal Mail news; Parcel and Postal Technology International, 2022).
        Regex("\\bnorth\\s*-?\\s*west\\s+(?:parcels?\\s+)?super\\s*-?\\s*hub\\b", RegexOption.IGNORE_CASE) to "Warrington$UK",
        Regex("\\bmidlands\\s+(?:parcels?\\s+)?super\\s*-?\\s*hub\\b", RegexOption.IGNORE_CASE) to "Daventry$UK",
    )

    /** The town of a known site named anywhere in [text], or null. */
    fun townFor(text: String): String? = sites.firstOrNull { (pattern, _) -> pattern.containsMatchIn(text) }?.second
}
