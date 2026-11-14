package com.ricmakepeace.courier.data

/** What a scanned barcode gave the Add screen. */
data class ScannedCode(
    /** The tracking number to fill in, with its likely carrier; null when the barcode holds none. */
    val match: TrackingMatch?,
    /**
     * The barcode's text when it was a link or a message rather than a bare code, for the on-device
     * AI to read as it does a share; null otherwise.
     */
    val text: String?,
)

/** The kind of barcode, as far as reading a tracking number goes. */
enum class BarcodeKind {
    /** EAN-13/8, UPC-A/E: a product's own code, never a tracking number. */
    PRODUCT,

    /** Interleaved 2 of 5: on a box usually ITF-14, a carton's product code (GTIN-14). */
    ITF,

    /** Everything else (Code 128, Code 39, Data Matrix, QR, PDF417). */
    OTHER,
}

/**
 * Turns a barcode scanned from a parcel label into the tracking number to add. Many label
 * barcodes hold more than the number (a routing postcode, a service code, a check digit), so
 * the layouts below are cut down to the number, but only when the barcode's shape (and, where
 * there is one, its check digit) leaves no doubt. Anything else is kept as it is if it could be
 * a tracking number, or read like shared text if it's a link or a message.
 *
 * Layouts handled (sources: carriers' label specs, Royal Mail's Mailmark spec, USPS Pub. 199 and
 * the open tracking_number_data project's formats and test numbers):
 * - USPS IMpb: "420" + ZIP or ZIP+4, then the 22 or 26-digit number (check digit must pass).
 * - FedEx: the 34-digit barcode (number = last 12, when the 14-digit check window passes and
 *   the two digits before the number are 00), Ground "96" barcode (number = last 15), and the
 *   PDF417 "[)>" message (number = its 5th field).
 * - DPD: "%" + postcode (7, may be space-padded) + parcel number (14) + service (3) + country (3).
 *   The "%" is required: without it, 27 digits could be anything.
 * - Yodel: "J" + "JD" + 16 digits (the leading J is the barcode's licence-plate prefix).
 * - Royal Mail Mailmark 2D ("JGB …"): the UPU number inside, if there is one.
 * - GS1 data (fields split by the group separator): only a field with a strong format counts.
 * - Routing-only barcodes ("420" + ZIP alone, "421" + country + postcode, DHL "2L…") and product
 *   barcodes: nothing.
 */
object BarcodeParser {

    private const val GS = '\u001D'
    private const val RS = '\u001E'
    private const val EOT = '\u0004'

    private val USPS_TRACKING = Regex("^9[1-5]\\d{20}(\\d{4})?$")
    private val USPS_ROUTING = Regex("^420(\\d{5}|\\d{9})$")
    /** GS1 AI 421: ISO numeric country + a postcode of 3–9 characters. */
    private val INTL_ROUTING = Regex("^421\\d{3}[0-9A-Z]{3,9}$")
    private val DHL_ROUTING = Regex("^2L[A-Z]{2}.+$")
    private val FEDEX_34 = Regex("^\\d{34}$")
    private val FEDEX_GROUND_96 = Regex("^96\\d{20}$")
    private val DPD_28 = Regex("^%.{7}(\\d{14})(\\d{3})(\\d{3})$")
    private val YODEL_LICENCE_PLATE = Regex("^J(JD\\d{16})$")
    private val MAILMARK_S10 = Regex("[A-Z]{2}\\d{9}GB")
    private val FREE_TEXT = Regex("\\s|://|^www\\.", RegexOption.IGNORE_CASE)
    private val DIGITS_12 = Regex("^\\d{12}$")

    /**
     * DPD's country field is the destination, not the network that issued the number, so it only
     * names the carrier where that network delivers locally; elsewhere the number's format decides.
     */
    private val DPD_COUNTRIES = mapOf("826" to "dpduk", "372" to "dpdie")

    /** Standard carrier alpha codes in FedEx/UPS label messages. */
    private fun carrierForScac(scac: String): String? = when {
        scac.startsWith("FDE") || scac.startsWith("FDX") || scac == "FEDX" -> "fedex"
        scac == "UPSN" || scac == "UPSS" -> "ups"
        else -> null
    }

    /**
     * [raw] is the barcode's text as the scanner read it; [kind] what sort of barcode it was.
     * [carriers], when known, limits the carrier to ones Parcel supports.
     */
    fun parse(raw: String, kind: BarcodeKind = BarcodeKind.OTHER, carriers: List<Carrier> = emptyList()): ScannedCode {
        val nothing = ScannedCode(null, null)
        if (kind == BarcodeKind.PRODUCT || raw.isBlank()) return nothing
        if (kind == BarcodeKind.ITF) {
            // ITF-14 is a carton's product code; only the lengths of FedEx's 12 and 15-digit numbers pass.
            val digits = raw.trim()
            if (!(digits.all { it.isDigit() } && (digits.length == 12 || digits.length == 15))) return nothing
        }

        if (raw.trimStart().startsWith("[)>")) {
            labelMessage(raw)?.let { return ScannedCode(withCarrier(it.first, it.second, carriers), null) }
        }

        val fields = raw.split(GS, RS, EOT).map { it.trim() }.filter { it.isNotEmpty() }
        if (fields.isEmpty()) return nothing
        val compact = fields.joinToString("").uppercase().filter { !it.isWhitespace() }
        if (compact.startsWith("JGB")) {
            // Royal Mail Mailmark 2D (padded with spaces): only tracked items carry a UPU number.
            val s10 = MAILMARK_S10.find(compact)?.value ?: return nothing
            return ScannedCode(withCarrier(s10, "rm", carriers), null)
        }
        // DPD before the free-text test: its postcode may be padded with spaces.
        for (field in fields) dpd(field.uppercase(), carriers)?.let { return ScannedCode(it, null) }

        if (raw.any { it == GS || it == RS || it == EOT }) {
            // GS1 data: alongside the number may be an SSCC, a GTIN-14 or a date, all just digits.
            // Only a field whose format is unmistakable counts; otherwise there's nothing to fill in.
            for (field in fields) strongCode(field.uppercase(), carriers)?.let { return ScannedCode(it, null) }
            return nothing
        }

        val readable = FREE_TEXT.containsMatchIn(raw.trim())
        if (!readable) {
            val t = compact
            code(t, carriers)?.let { return ScannedCode(it, null) }
            if (isRoutingOnly(t)) return nothing
        }

        // A link, a message, or an unknown code: the share path finds the number in it.
        val text = raw.trim()
        val match = CarrierDetector.extractFromText(text, carriers)
        return ScannedCode(match, if (readable) text else null)
    }

    /** DPD's label barcode, read before spaces are removed. */
    private fun dpd(field: String, carriers: List<Carrier>): TrackingMatch? {
        val m = DPD_28.matchEntire(field) ?: return null
        val (parcel, _, country) = m.destructured
        return withCarrier(parcel, DPD_COUNTRIES[country], carriers)
    }

    /**
     * A single code (spaces removed, upper case), cut down to its tracking number when its layout is
     * certain; null if it isn't one. Known formats are tried before the routing shapes, so a real
     * number that happens to start "420" or "421" isn't thrown away.
     */
    private fun code(t: String, carriers: List<Carrier>): TrackingMatch? {
        usps420(t)?.let { return withCarrier(it, "usps", carriers) }
        fedex34(t)?.let { return withCarrier(it, "fedex", carriers) }
        if (FEDEX_GROUND_96.matches(t)) {
            val number = t.takeLast(15)
            if (Checks.gs1Mod10(number)) return withCarrier(number, "fedex", carriers)
        }
        YODEL_LICENCE_PLATE.matchEntire(t)?.let { return withCarrier(it.groupValues[1], "yodel", carriers) }
        // "420" + ZIP+4 is 12 digits, like a FedEx number: only a FedEx check digit tells them apart.
        if (USPS_ROUTING.matches(t) && !(DIGITS_12.matches(t) && Checks.fedex12(t))) return null
        if (CarrierDetector.guess(t).isNotEmpty()) return withCarrier(t, null, carriers)
        return null
    }

    /**
     * A GS1 field whose format can't be mistaken for other GS1 data: one with letters (UPU
     * "AB123456789GB", UPS "1Z…", Amazon "TBA…"), a USPS number whose check digit passes, or an
     * SSCC with a carrier's company prefix. Digits-only fields of other shapes (SSCCs, GTIN-14s)
     * aren't taken as FedEx or DPD numbers.
     */
    private fun strongCode(field: String, carriers: List<Carrier>): TrackingMatch? {
        val t = field.filter { !it.isWhitespace() }
        usps420(t)?.let { return withCarrier(it, "usps", carriers) }
        if (USPS_TRACKING.matches(t) && Checks.gs1Mod10(t)) return withCarrier(t, "usps", carriers)
        if (t.startsWith(DHL_SSCC_PREFIX) && t.length == 20 && Checks.gs1Mod10(t)) return withCarrier(t, null, carriers)
        if (t.any { it.isLetter() } && !isRoutingOnly(t)) {
            YODEL_LICENCE_PLATE.matchEntire(t)?.let { return withCarrier(it.groupValues[1], "yodel", carriers) }
            if (CarrierDetector.guess(t).isNotEmpty()) return withCarrier(t, null, carriers)
        }
        return null
    }

    /**
     * USPS IMpb with its routing prefix: "420" + ZIP (5) or ZIP+4 (9), then a 22 or 26-digit number
     * starting 91–95 whose check digit passes. When both splits fit (a 34-digit barcode can be
     * ZIP+4 + 22 or ZIP + 26), the usual 22-digit number wins.
     */
    private fun usps420(t: String): String? {
        if (!t.startsWith("420") || !t.all { it.isDigit() }) return null
        val fits = listOf(9, 5).mapNotNull { zip ->
            t.takeIf { it.length > 3 + zip }?.substring(3 + zip)?.takeIf { USPS_TRACKING.matches(it) && Checks.gs1Mod10(it) }
        }
        return fits.firstOrNull { it.length == 22 } ?: fits.firstOrNull()
    }

    /**
     * FedEx's 34-digit barcode: its last 14 digits are a 13-digit serial and a check digit. The
     * tracking number is the last 12 when the check passes and the serial starts "00" (as every
     * known example does); otherwise the barcode isn't cut.
     */
    private fun fedex34(t: String): String? {
        if (!FEDEX_34.matches(t)) return null
        val window = t.takeLast(14)
        return if (window.startsWith("00") && Checks.fedex14(window)) t.takeLast(12) else null
    }

    /** Barcodes on a label that only route the parcel (destination postcode and the like). */
    private fun isRoutingOnly(t: String): Boolean =
        USPS_ROUTING.matches(t) || INTL_ROUTING.matches(t) || DHL_ROUTING.matches(t)

    /**
     * The ANSI MH10.8.3 message on FedEx (PDF417) and UPS labels: "[)>" RS "01" GS, then
     * version + postcode, country, service, tracking number, carrier code, separated by GS.
     * Returns the number and carrier, or null if it isn't that layout.
     */
    private fun labelMessage(raw: String): Pair<String, String?>? {
        val body = raw.trimStart().removePrefix("[)>").trimStart(RS)
        val record = body.split(RS).firstOrNull { it.startsWith("01$GS") } ?: return null
        val f = record.split(GS)
        if (f.size < 5) return null
        val number = f[4].uppercase().filter { it.isLetterOrDigit() }
        if (number.length !in 8..40 || number.none { it.isDigit() }) return null
        val carrier = f.getOrNull(5)?.trim()?.uppercase()?.let(::carrierForScac)
        return number to carrier
    }

    /** [number] with [preferred] if Parcel supports it, else the best format guess Parcel supports. */
    private fun withCarrier(number: String, preferred: String?, carriers: List<Carrier>): TrackingMatch {
        if (carriers.isEmpty()) return TrackingMatch(number, preferred ?: CarrierDetector.guess(number).firstOrNull())
        val code = preferred?.takeIf { p -> carriers.any { it.code == p } }
            ?: CarrierDetector.guess(number, carriers).firstOrNull()?.code
        return TrackingMatch(number, code)
    }

    /** GS1 company prefix in DHL's SSCCs (DHL Paket labels). */
    private const val DHL_SSCC_PREFIX = "00340434"

    /** Check digits, so a number is only cut out of a longer barcode when it's certainly there. */
    internal object Checks {
        /** GS1/USPS mod 10: from the right, data digits weigh 3, 1, 3, …; the last digit is the check. */
        fun gs1Mod10(digits: String): Boolean {
            if (digits.length < 2 || !digits.all { it.isDigit() }) return false
            val data = digits.dropLast(1)
            var sum = 0
            for (i in data.indices) {
                val d = data[data.length - 1 - i] - '0'
                sum += if (i % 2 == 0) d * 3 else d
            }
            return (10 - sum % 10) % 10 == digits.last() - '0'
        }

        /** FedEx Express 12-digit: the first 11 digits weigh 3, 1, 7, 3, 1, 7, … from the left; sum mod 11, mod 10. */
        fun fedex12(digits: String): Boolean = weighted(digits, 12, intArrayOf(3, 1, 7))

        /** The last 14 digits of FedEx's 34-digit barcode: 13 digits weigh 1, 7, 3, … from the left; mod 11, mod 10. */
        fun fedex14(digits: String): Boolean = weighted(digits, 14, intArrayOf(1, 7, 3))

        private fun weighted(digits: String, length: Int, weights: IntArray): Boolean {
            if (digits.length != length || !digits.all { it.isDigit() }) return false
            var sum = 0
            for (i in 0 until length - 1) sum += (digits[i] - '0') * weights[i % weights.size]
            return sum % 11 % 10 == digits.last() - '0'
        }
    }
}
