package com.ricmakepeace.courier.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Which time zone a carrier's scan times are in, where that's known with confidence. Parcel passes
 * each scan's time on as the carrier wrote it: the local time where the scan was made, with no
 * zone. The screens show it as given; this says when to add "GMT" after it, and lets the
 * notification turn it into a true moment.
 *
 * A missing zone is fine, a wrong one is not, so a scan gets a zone only from:
 * - its location naming a country that keeps one clock ("Koeln, Germany", "Shenzhen, China", "GB");
 * - or the carrier working within one such country (Royal Mail, Deutsche Post…), but only when
 *   nothing in the delivery hints that it crossed a border. A Royal Mail parcel from China shows
 *   the Chinese scans in China's time, and they often name no country, so once a parcel looks
 *   international its unnamed scans get no zone at all.
 * Global carriers (UPS, DHL Express, Cainiao…) and countries with several zones (US, Canada,
 * Australia, Spain with the Canaries…) give none.
 */
object ScanZones {

    /**
     * Countries where all that the ISO code covers keeps one clock. Their overseas parts that have
     * codes of their own (Réunion, Greenland, Åland…) don't count against them; ones that share the
     * code do, which rules out Spain (Canaries), Portugal (Azores) and New Zealand (Chatham). China
     * is Beijing time, which carriers use in Xinjiang too.
     */
    private val countryZones: Map<String, ZoneId> = mapOf(
        "GB" to "Europe/London", "IE" to "Europe/Dublin", "FR" to "Europe/Paris", "BE" to "Europe/Brussels",
        "NL" to "Europe/Amsterdam", "LU" to "Europe/Luxembourg", "DE" to "Europe/Berlin", "AT" to "Europe/Vienna",
        "CH" to "Europe/Zurich", "IT" to "Europe/Rome", "MT" to "Europe/Malta", "DK" to "Europe/Copenhagen",
        "NO" to "Europe/Oslo", "SE" to "Europe/Stockholm", "FI" to "Europe/Helsinki", "EE" to "Europe/Tallinn",
        "LV" to "Europe/Riga", "LT" to "Europe/Vilnius", "PL" to "Europe/Warsaw", "CZ" to "Europe/Prague",
        "SK" to "Europe/Bratislava", "HU" to "Europe/Budapest", "SI" to "Europe/Ljubljana", "HR" to "Europe/Zagreb",
        "RO" to "Europe/Bucharest", "BG" to "Europe/Sofia", "GR" to "Europe/Athens", "TR" to "Europe/Istanbul",
        "IL" to "Asia/Jerusalem", "SA" to "Asia/Riyadh", "AE" to "Asia/Dubai", "IN" to "Asia/Kolkata",
        "TH" to "Asia/Bangkok", "VN" to "Asia/Ho_Chi_Minh", "MY" to "Asia/Kuala_Lumpur", "SG" to "Asia/Singapore",
        "CN" to "Asia/Shanghai", "HK" to "Asia/Hong_Kong", "TW" to "Asia/Taipei", "KR" to "Asia/Seoul",
        "JP" to "Asia/Tokyo",
    ).mapValues { ZoneId.of(it.value) }

    /**
     * Parcel's codes for carriers that work within one of those countries: national posts and
     * carriers whose code or tracking site names the country (see [TrackingLinks]). Not "hermes",
     * which could be Hermes Germany or Evri in the UK.
     */
    private val carrierCountries: Map<String, String> = buildMap {
        fun add(country: String, vararg codes: String) = codes.forEach { put(it, country) }
        add("GB", "rm", "dpduk", "myher", "yodel", "inpostuk", "dhluk", "dx", "arrowxl", "inter", "amzluk", "amshipuk")
        add("IE", "anpost", "dpdie", "amzlie")
        add("DE", "dp", "her2mann", "gelpcode", "amzlde")
        add("FR", "lp", "chrono", "dpdfrpcode", "amzlfr", "amshipfr")
        add("NL", "tntp", "dhlnl", "amzlnl")
        add("BE", "bpost", "amzlbe")
        add("IT", "it", "bartol", "dpditpcode", "glsit", "inpostit", "amzlit", "amshipit")
        add("CH", "swiss", "quickpac")
        add("AT", "at", "dpdat")
        add("PL", "inpost", "poland", "dpdpoland", "paczka", "dhlpoland", "amzlpl")
        add("SE", "se", "amzlse")
        add("DK", "dk")
        add("NO", "nor")
        add("FI", "posti", "matka")
        add("EE", "ee")
        add("LT", "litva")
        add("CZ", "ceska", "ppl")
        add("SK", "slovak")
        add("HR", "hr")
        add("GR", "geniki", "acs")
        add("MT", "malta")
        add("TR", "amzltr")
        add("AE", "amzlae")
        add("SA", "amzlsa")
        add("IN", "bluedart", "amzlin")
        add("TH", "thai")
        add("MY", "malpos")
        add("SG", "sing", "amzlsg")
        add("HK", "hk")
        add("KR", "kor")
        add("JP", "jp", "yamato", "amzljp")
        add("IL", "il")
    }

    /** Other ways carriers name countries, beyond the English names Java knows. */
    private val aliases: Map<String, String> = mapOf(
        "uk" to "GB", "u.k." to "GB", "great britain" to "GB", "britain" to "GB", "england" to "GB",
        "scotland" to "GB", "wales" to "GB", "northern ireland" to "GB",
        "eire" to "IE", "republic of ireland" to "IE", "deutschland" to "DE", "holland" to "NL",
        "the netherlands" to "NL", "czech republic" to "CZ", "turkey" to "TR", "turkiye" to "TR",
        "hong kong" to "HK", "hong kong sar" to "HK", "korea" to "KR", "republic of korea" to "KR",
        "prc" to "CN", "p.r. china" to "CN", "mainland china" to "CN", "people's republic of china" to "CN",
        "uae" to "AE", "viet nam" to "VN", "usa" to "US", "u.s.a." to "US", "united states of america" to "US",
    )

    private val isoCodes: Set<String> by lazy { Locale.getISOCountries().toSet() }

    /** Every country name we know, lower case, to its ISO code. */
    private val countryNames: Map<String, String> by lazy {
        isoCodes.associateBy { code ->
            Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.ENGLISH).lowercase(Locale.ROOT)
        } + aliases
    }

    /**
     * Two-letter US state and Canadian province codes that are also country codes: "Dover, DE" is
     * in Delaware, so a bare code after one comma only counts as a country when it isn't one of these.
     */
    private val regionCodes = (
        "AL AK AZ AR CA CO CT DE FL GA HI ID IL IN IA KS KY LA ME MD MA MI MN MS MO MT NE NV NH NJ NM NY " +
            "NC ND OH OK OR PA RI SC SD TN TX UT VT VA WA WV WI WY DC AB BC MB NB NL NS NT NU ON PE QC SK YT"
        ).split(' ').toSet()

    /** Words that only come up when a parcel crosses a border. */
    private val borderWords = Regex(
        "\\b(?:customs|export(?:ed|s|ing)?|import(?:ed|s|ing)?|abroad|overseas|international(?:ly)?|worldwide|" +
            "countr(?:y|ies)|origin|borders?|office of exchange)\\b",
        RegexOption.IGNORE_CASE,
    )

    /**
     * A country named in update text where it says where the parcel is, was or is going: after
     * "in", "to", "from" and the like, or after a comma ("Leipzig, Germany"). Not anywhere at all,
     * so "Signed for by JORDAN" names no country.
     */
    private val countryInText: Regex by lazy {
        val names = countryNames.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        Regex(
            "(?:\\b(in|into|to|from|via|left|leaving|entered|reached)\\s+(?:the\\s+)?|(,)\\s*)($names)(?![\\p{L}\\p{N}])",
            RegexOption.IGNORE_CASE,
        )
    }

    private val spaces = Regex("\\s+")

    /** A Universal Postal Union number, e.g. "RR123456789CN": the last two letters are the sending post's country. */
    private val s10 = Regex("^[A-Z]{2}\\d{9}([A-Z]{2})$")

    /**
     * The zone each of [d]'s scans was timed in, where known. Scans whose date carries its own
     * offset are left out: [DateParse] has already put those in the phone's time.
     */
    fun of(d: Delivery): Map<DeliveryEvent, ZoneId> {
        val home = carrierCountries[d.carrierCode.lowercase(Locale.ROOT)]
        val domestic = home != null && !crossesBorder(d, home)
        val zones = HashMap<DeliveryEvent, ZoneId>()
        for (e in d.events) {
            if (DateParse.parse(e.date)?.ownOffset == true) continue
            val country = countryIn(e.location, strict = true) ?: home.takeIf { domestic }
            country?.let(countryZones::get)?.let { zones[e] = it }
        }
        return zones
    }

    /**
     * The moment of [d]'s latest scan, for the notification's timestamp: in the scan's zone where
     * known, otherwise read as [phone]'s time. Null when the scan has no time of day.
     */
    fun latestScanInstant(d: Delivery, phone: ZoneId = ZoneId.systemDefault()): Instant? {
        val latest = d.latestEvent ?: return null
        val parsed = DateParse.parse(latest.date)?.takeIf { it.hasTime } ?: return null
        return parsed.dateTime.atZone(of(d)[latest] ?: phone).toInstant()
    }

    /**
     * The zone's name to show after a scan's [time], or null when it isn't needed: when [zone]
     * isn't known, or keeps the same clock as [phone] at that moment (so a UK scan seen on a UK
     * phone has none, but has "BST" on a phone in New York in July). [long] gives the full name
     * for TalkBack ("British Summer Time"). Where Java has no abbreviation it gives "GMT+08:00";
     * one that could mean two clocks ([ambiguous]) becomes "GMT+8".
     */
    fun label(time: LocalDateTime, zone: ZoneId?, phone: ZoneId, locale: Locale = Locale.getDefault(), long: Boolean = false): String? {
        val scan = time.atZone(zone ?: return null)
        if (phone.rules.getOffset(scan.toInstant()) == scan.offset) return null
        if (long) return scan.format(DateTimeFormatter.ofPattern("zzzz", locale))
        // An abbreviation that means two clocks is worse than none: the gap from GMT instead ("GMT+8").
        return scan.format(DateTimeFormatter.ofPattern("zzz", locale)).takeIf { it !in ambiguous }
            ?: scan.format(DateTimeFormatter.ofPattern("O", locale))
    }

    /** "CST" is China's time and US Central; "IST" is India's, Israel's and Ireland's summer time. */
    private val ambiguous = setOf("CST", "IST")

    /** Whether anything in [d] hints that it was scanned outside its carrier's [home] country. */
    private fun crossesBorder(d: Delivery, home: String): Boolean {
        s10.matchEntire(d.trackingNumber.trim().uppercase(Locale.ROOT))?.let { if (it.groupValues[1] != home) return true }
        return d.events.any { e ->
            val foreignPlace = countryIn(e.location, strict = false)?.let { it != home } == true
            foreignPlace || listOfNotNull(e.text, e.location, e.additional).any { borderWords.containsMatchIn(it) } ||
                countryInText.findAll(e.text).any { m ->
                    // "arrived in the UK" means it came from abroad; "Hinckley, United Kingdom" doesn't.
                    countryNames[m.groupValues[3].lowercase(Locale.ROOT)] != home || m.groupValues[1].isNotEmpty()
                }
        }
    }

    /**
     * The country a scan's location ends with ("Shenzhen, China", "LEIPZIG - GERMANY", "GB"), as an
     * ISO code. A bare two-letter code counts when it's the whole location or ends three or more
     * parts; after one comma it could be a US state or Canadian province, so when [strict] it
     * counts only if it can't be one of those.
     */
    internal fun countryIn(location: String?, strict: Boolean): String? {
        val parts = location?.split(",", " - ", " – ")?.map { it.trim() }?.filter { it.isNotEmpty() }
        val last = parts?.lastOrNull() ?: return null
        countryNames[last.lowercase(Locale.ROOT).replace(spaces, " ")]?.let { return it }
        val isCode = last.length == 2 && last.all { it in 'A'..'Z' } && last in isoCodes
        return last.takeIf { isCode && (!strict || parts.size != 2 || last !in regionCodes) }
    }
}
