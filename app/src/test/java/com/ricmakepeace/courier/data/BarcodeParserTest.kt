package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Payloads shaped like the barcodes on real labels (numbers from carriers' specs and examples). */
class BarcodeParserTest {

    private val gs = '\u001D'
    private val rs = '\u001E'
    private val eot = '\u0004'

    private fun match(raw: String, carriers: List<Carrier> = emptyList()) = BarcodeParser.parse(raw, carriers = carriers).match
    private fun nothing(raw: String, kind: BarcodeKind = BarcodeKind.OTHER) {
        val r = BarcodeParser.parse(raw, kind)
        assertNull("expected no number in $raw", r.match)
    }

    // The tracking number on its own (most 1D label barcodes)

    @Test
    fun plainNumbersPassThroughWithTheirCarrier() {
        assertEquals(TrackingMatch("1Z5R89390357567127", "ups"), match("1Z5R89390357567127"))
        assertEquals(TrackingMatch("AB123456789GB", "rm"), match("AB123456789GB"))
        assertEquals(TrackingMatch("H00A0A0012345678", "myher"), match("H00A0A0012345678"))
        assertEquals(TrackingMatch("TBA303030303030", "amzluk"), match("TBA303030303030"))
        assertEquals(TrackingMatch("15501234567890", "dpduk"), match("15501234567890"))
        assertEquals(TrackingMatch("1234567890", "dhl"), match("1234567890"))
        assertEquals(TrackingMatch("JD0002242617644732", "yodel"), match("JD0002242617644732"))
        assertEquals(TrackingMatch("9400111206206406260787", "usps"), match("9400111206206406260787"))
        assertEquals(TrackingMatch("JJD000390007843526781", "dhl"), match("JJD000390007843526781"))
    }

    @Test
    fun trimsAndUppercases() {
        assertEquals(TrackingMatch("1Z5R89390357567127", "ups"), match("  1z5r89390357567127\n"))
    }

    // USPS IMpb: "420" + ZIP or ZIP+4 in front of the number

    @Test
    fun uspsDropsTheZipPrefix() {
        assertEquals(TrackingMatch("9400111206206406260787", "usps"), match("420787459400111206206406260787"))
        assertEquals(TrackingMatch("9261290336128704042634", "usps"), match("420902459261290336128704042634"))
    }

    @Test
    fun uspsZipPlus26DigitNumberIn34Digits() {
        // 420 + ZIP (5) + a 26-digit IMpb number; the ZIP+4 split doesn't fit.
        assertEquals(TrackingMatch("92748931507708513018050063", "usps"), match("42010001" + "92748931507708513018050063"))
    }

    @Test
    fun uspsDropsAZipPlus4Prefix() {
        assertEquals(TrackingMatch("9200190132607600833457", "usps"), match("4201002334249200190132607600833457"))
    }

    @Test
    fun uspsWithTheGs1Separator() {
        assertEquals(TrackingMatch("9400111206206406260787", "usps"), match("42078745${gs}9400111206206406260787"))
        assertEquals(TrackingMatch("9400111206206406260787", "usps"), match("${gs}42078745${gs}9400111206206406260787"))
    }

    @Test
    fun uspsWithABadCheckDigitIsNotCut() {
        // Last digit changed: not certain, so the 420 prefix stays.
        assertEquals("420787459400111206206406260788", match("420787459400111206206406260788")?.trackingNumber)
    }

    @Test
    fun numbersStartingLikeRoutingCodesAreKept() {
        assertEquals(TrackingMatch("4211234567", "dhl"), match("4211234567"))
        assertEquals(TrackingMatch("4201234567", "dhl"), match("4201234567"))
        assertEquals(TrackingMatch("42112345678901", "dpduk"), match("42112345678901"))
        assertEquals("421123456789012", match("421123456789012")?.trackingNumber)
        // 12 digits starting 420: ZIP+4 routing unless FedEx's check digit passes.
        assertTrue(BarcodeParser.Checks.fedex12("420123456787"))
        assertEquals(TrackingMatch("420123456787", "fedex"), match("420123456787"))
    }

    @Test
    fun routingBarcodesAloneHoldNoNumber() {
        nothing("42010001") // UPS/FedEx label: 420 + ZIP
        nothing("420100011234") // 420 + ZIP+4
        nothing("421826SW1A1AA") // international postcode routing
        nothing("42127610115") // 421 + Germany + 10115
        nothing("2LGBSW1A1AA+48000000") // DHL Express routing
    }

    // FedEx

    @Test
    fun fedex34DigitBarcodeIsTheLast12() {
        assertEquals(TrackingMatch("779017972697", "fedex"), match("1001921334250001000300779017972697"))
        assertEquals(TrackingMatch("617767839437", "fedex"), match("1001901781990001000300617767839437"))
        assertEquals(TrackingMatch("871079919940", "fedex"), match("1195266473930007521100871079919940"))
        assertEquals(TrackingMatch("776632517510", "fedex"), match("9622001900000000000000776632517510"))
    }

    @Test
    fun fedex34WithABadCheckDigitIsKeptWhole() {
        assertEquals("1001921334250001000300779017972698", match("1001921334250001000300779017972698")?.trackingNumber)
    }

    @Test
    fun fedex34ChecksTheWhole14DigitWindow() {
        // The last 12 pass FedEx's 12-digit check, but the two digits before them break the 14-digit one.
        assertEquals("1001921334250001000310779017972697", match("1001921334250001000310779017972697")?.trackingNumber)
        // The 14-digit window passes, but doesn't start 00: no known layout, so not cut.
        assertTrue(BarcodeParser.Checks.fedex14("41779017972697"))
        assertEquals("1001921334250001000341779017972697", match("1001921334250001000341779017972697")?.trackingNumber)
    }

    @Test
    fun fedexGround96IsTheLast15() {
        assertEquals(TrackingMatch("987654312345672", "fedex"), match("9611020987654312345672"))
    }

    @Test
    fun fedexPdf417Message() {
        val raw = "[)>${rs}01${gs}0238116${gs}840${gs}020${gs}794621414230${gs}FDEB${gs}${gs}${gs}1/1${gs}2.0LB${gs}N${gs}${gs}MEMPHIS${gs}TN${gs}${rs}$eot"
        assertEquals(TrackingMatch("794621414230", "fedex"), match(raw))
    }

    @Test
    fun upsLabelMessage() {
        val raw = "[)>${rs}01${gs}96SW1A1AA${gs}826${gs}011${gs}1Z5R89390357567127${gs}UPSN${gs}5R8939${gs}${rs}$eot"
        assertEquals(TrackingMatch("1Z5R89390357567127", "ups"), match(raw))
    }

    // DPD, Yodel, DHL

    @Test
    fun dpdLabelBarcodeIsTheParcelNumber() {
        assertEquals(TrackingMatch("15501234567890", "dpduk"), match("%SW1A1AA15501234567890101826"))
        assertEquals(TrackingMatch("15501234567890", "dpdie"), match("%D02X28515501234567890101372"))
        // Other destinations don't say which DPD network issued it: the number's format decides.
        assertEquals(TrackingMatch("15501234567890", "dpduk"), match("%750100015501234567890101250"))
        // DPD Germany's example: the country isn't one with its own code here, so the format decides.
        assertEquals(TrackingMatch("09980000020033", "dpduk"), match("%008182709980000020033350276"))
    }

    @Test
    fun dpdWithASpacePaddedPostcode() {
        assertEquals(TrackingMatch("15501234567890", "dpduk"), match("%E1 6AN 15501234567890101826"))
        assertEquals(TrackingMatch("15501234567890", "dpduk"), match("%E16AN  15501234567890101826"))
    }

    @Test
    fun yodelDropsTheLicencePlatePrefix() {
        assertEquals(TrackingMatch("JD0002257639032011", "yodel"), match("JJD0002257639032011"))
    }

    @Test
    fun dhlSsccIsKept() {
        assertEquals(TrackingMatch("00340434161094042557", "dhl"), match("00340434161094042557"))
        // With further GS1 fields after it.
        val r = BarcodeParser.parse("00340434161094042557${gs}4012345")
        assertEquals(TrackingMatch("00340434161094042557", "dhl"), r.match)
        assertNull(r.text) // GS1 data, not a message for the AI
    }

    @Test
    fun gs1FieldsNeedAStrongFormat() {
        // SSCC (not DHL's) + GTIN-14: digits that would otherwise pass as FedEx or DPD.
        nothing("00012345600000000027${gs}0215012345678907")
        nothing("${gs}0215012345678907${gs}15261231")
        // A UPU number among other GS1 fields is taken.
        assertEquals(TrackingMatch("AB123456789GB", "rm"), match("00012345600000000027${gs}AB123456789GB"))
        assertEquals(TrackingMatch("1Z5R89390357567127", "ups"), match("${gs}1Z5R89390357567127${gs}4012345"))
        // A USPS number only with a good check digit.
        nothing("${gs}9400111206206406260788")
    }

    // Royal Mail Mailmark 2D

    @Test
    fun mailmarkWithATrackingNumber() {
        val raw = "JGB 621000123412345678EC1A1BB1A 0SW1A1AA      AB123456789GB        "
        assertEquals(TrackingMatch("AB123456789GB", "rm"), match(raw))
    }

    @Test
    fun mailmarkWithoutOneHoldsNothing() {
        val r = BarcodeParser.parse("JGB 621000123412345678EC1A1BB1A 0SW1A1AA      ORDER 5521        ")
        assertNull(r.match)
        assertNull(r.text) // not given to the AI: it's a routing code, not a message
    }

    // Links and messages (QR codes on dispatch slips)

    @Test
    fun trackingLinkGoesThroughTheSharePath() {
        val url = "https://www.royalmail.com/track-your-item#/tracking-results/AB123456789GB"
        val r = BarcodeParser.parse(url)
        assertEquals(TrackingMatch("AB123456789GB", "rm"), r.match)
        assertEquals(url, r.text)
    }

    @Test
    fun messageIsOfferedToTheAi() {
        val text = "Order 5521 shipped with UPS. Tracking: 1Z5R89390357567127. Thank you!"
        val r = BarcodeParser.parse(text)
        assertEquals(TrackingMatch("1Z5R89390357567127", "ups"), r.match)
        assertEquals(text, r.text)
    }

    @Test
    fun linkWithoutANumberStillGoesToTheAi() {
        val r = BarcodeParser.parse("https://example.com/returns")
        assertNull(r.match)
        assertNotNull(r.text)
    }

    // Unknown codes and junk

    @Test
    fun unknownCodeThatCouldBeANumberIsKeptRaw() {
        assertEquals(TrackingMatch("520113017830399002635019", null), match("520113017830399002635019"))
        assertEquals(TrackingMatch("XY12345678", null), match("XY12345678"))
    }

    @Test
    fun junkGivesNothing() {
        nothing("")
        nothing("   ")
        nothing("hello")
        nothing("12345")
        nothing("$gs$rs$eot")
    }

    @Test
    fun productBarcodesGiveNothing() {
        nothing("5012345678900", BarcodeKind.PRODUCT)
        nothing("012345678905", BarcodeKind.PRODUCT)
    }

    @Test
    fun itf14IsACartonCode() {
        nothing("15012345678907", BarcodeKind.ITF) // GTIN-14
        assertEquals(TrackingMatch("779017972697", "fedex"), BarcodeParser.parse("779017972697", BarcodeKind.ITF).match)
    }

    // Carriers Parcel supports

    @Test
    fun carrierLimitedToParcelsList() {
        val carriers = listOf(Carrier("dpduk", "DPD UK", emptyList(), 0), Carrier("fedex", "FedEx", emptyList(), 0))
        // dpdie isn't in the list: the format's best supported guess instead.
        assertEquals(TrackingMatch("15501234567890", "dpduk"), match("%D02X28515501234567890101372", carriers))
        assertEquals(TrackingMatch("779017972697", "fedex"), match("1001921334250001000300779017972697", carriers))
    }

    // Check digits

    @Test
    fun checkDigits() {
        assertTrue(BarcodeParser.Checks.gs1Mod10("9400111206206406260787"))
        assertFalse(BarcodeParser.Checks.gs1Mod10("9400111206206406260788"))
        assertTrue(BarcodeParser.Checks.gs1Mod10("00340434161094042557"))
        assertTrue(BarcodeParser.Checks.fedex12("779017972697"))
        assertTrue(BarcodeParser.Checks.fedex12("986578788855"))
        assertFalse(BarcodeParser.Checks.fedex12("779017972698"))
    }
}
