package com.ricmakepeace.courier.data

import java.net.URLEncoder

/**
 * Each carrier's own tracking page with the tracking number filled in, for the detail screen's
 * "Track on website" button (as in Parcel). Parcel's API has no such links, so they're kept here,
 * keyed by Parcel's carrier codes. Carriers not listed get no button. The one exception to "the
 * carrier's own tracking page" is Amazon retail orders (see [amazonRetailDomains]).
 *
 * Links were checked on 2026-11-12 (and the later additions on 2026-11-14) with a made-up number:
 * each opened the carrier's tracking page and, where the page could be rendered, showed the number
 * (some sites refuse scripted checks, but the link format is the one they use). Sites change, so
 * a link that stops working should be fixed or removed here.
 */
object TrackingLinks {

    private const val N = "{n}"

    /**
     * Parcel's "Amazon <country>" codes (amzl*) are for ordinary retail orders. Amazon Shipping's
     * tracker (track.amazon.*) doesn't find those; they can only be tracked inside the customer's
     * Amazon account. So an order number (ddd-ddddddd-ddddddd) opens that order's page on the
     * country's Amazon store, and anything else (e.g. a TBA number) opens that store's order list,
     * which can't show the one parcel. Each code maps to its store's domain (all checked 2026-11-16).
     * Amazon Shipping (amship*) and third-party sellers (swiship) keep their own trackers below.
     */
    private val amazonRetailDomains: Map<String, String> = mapOf(
        "amzlae" to "amazon.ae",
        "amzlau" to "amazon.com.au",
        "amzlbe" to "amazon.com.be",
        "amzlbr" to "amazon.com.br",
        "amzlca" to "amazon.ca",
        "amzlde" to "amazon.de",
        "amzleg" to "amazon.eg",
        "amzles" to "amazon.es",
        "amzlfr" to "amazon.fr",
        "amzlie" to "amazon.ie",
        "amzlin" to "amazon.in",
        "amzlit" to "amazon.it",
        "amzljp" to "amazon.co.jp",
        "amzlmx" to "amazon.com.mx",
        "amzlnl" to "amazon.nl",
        "amzlpl" to "amazon.pl",
        "amzlsa" to "amazon.sa",
        "amzlse" to "amazon.se",
        "amzlsg" to "amazon.sg",
        "amzltr" to "amazon.com.tr",
        "amzluk" to "amazon.co.uk",
        "amzlus" to "amazon.com",
    )
    private val amazonOrderNumber = Regex("""\d{3}-\d{7}-\d{7}""")

    private val templates: Map<String, String> = mapOf(
        // UK
        "rm" to "https://www.royalmail.com/track-your-item#/tracking-results/$N",
        "dpduk" to "https://track.dpd.co.uk/search?reference=$N",
        "myher" to "https://www.evri.com/track/parcel/$N/details",
        "yodel" to "https://www.yodel.co.uk/track/$N",
        "inpostuk" to "https://inpost.co.uk/tracking/result?parcel_code=$N",
        "dhluk" to "https://track.dhlecommerce.co.uk/?con=$N",
        "dx" to "https://my.dxdelivery.com/?ref=$N",
        "p2g" to "https://www.parcel2go.com/tracking/$N",
        "arrowxl" to "https://askaxl.co.uk/tracking?upi=$N",
        "anpost" to "https://www.anpost.com/Post-Parcels/Track/History?item=$N",
        "dpdie" to "https://www.dpd.ie/tracking/?consignmentNumber=$N",
        "inter" to "https://track.dpdlocal.co.uk/search?reference=$N", // Interlink Express, now DPD Local
        "ocs" to "https://www.ocsworldwide.co.uk/Tracking.aspx?cwb=$N",
        "ecoscoot" to "https://ecoscooting.com/tracking/$N",
        // Amazon Shipping, whose tracker does find its parcels (retail codes: see amazonRetailDomains)
        "amshipuk" to "https://track.amazon.co.uk/tracking/$N",
        "amshipfr" to "https://track.amazon.fr/tracking/$N",
        "amshipit" to "https://track.amazon.it/tracking/$N",
        "swiship" to "https://www.swiship.com/track?id=$N",
        // International
        "ups" to "https://www.ups.com/track?tracknum=$N",
        "fedex" to "https://www.fedex.com/fedextrack/?trknbr=$N",
        "usps" to "https://tools.usps.com/go/TrackConfirmAction?tLabels=$N",
        "dhl" to "https://www.dhl.com/global-en/home/tracking/tracking-express.html?submit=1&tracking-id=$N",
        // DHL's other services all open its shared tracking page.
        "dhlgm" to "https://www.dhl.com/global-en/home/tracking.html?submit=1&tracking-id=$N",
        "dhlgf" to "https://www.dhl.com/global-en/home/tracking.html?submit=1&tracking-id=$N",
        "dhlfreight" to "https://www.dhl.com/global-en/home/tracking.html?submit=1&tracking-id=$N",
        "dhlsc" to "https://www.dhl.com/global-en/home/tracking.html?submit=1&tracking-id=$N",
        "dhlnl" to "https://www.dhl.com/global-en/home/tracking.html?submit=1&tracking-id=$N",
        "dhlpoland" to "https://www.dhl.com/global-en/home/tracking.html?submit=1&tracking-id=$N",
        "dhlspain" to "https://www.dhl.com/global-en/home/tracking.html?submit=1&tracking-id=$N",
        "aramex" to "https://www.aramex.com/us/en/track/results?ShipmentNumber=$N",
        "maersk" to "https://www.maersk.com/tracking/$N",
        "dsv" to "https://www.dsv.com/mydsv/tracking-public/?refNumber=$N",
        "sch" to "https://www.dsv.com/mydsv/tracking-public/?refNumber=$N", // DB Schenker, now part of DSV
        "easyship" to "https://www.trackmyshipment.co/shipment-tracking/$N",
        "tnt" to "https://www.tnt.com/express/en_gb/site/shipping-tools/tracking.html?searchType=con&cons=$N",
        "tntfr" to "https://www.tnt.com/express/en_gb/site/shipping-tools/tracking.html?searchType=con&cons=$N",
        "tntit" to "https://www.tnt.com/express/en_gb/site/shipping-tools/tracking.html?searchType=con&cons=$N",
        "upsmi" to "https://www.ups.com/track?tracknum=$N",
        "fedpl" to "https://www.fedex.com/fedextrack/?trknbr=$N",
        "trpack" to "https://www.fedex.com/fedextrack/?trknbr=$N", // TrakPak (FedEx Cross Border)
        "sf" to "https://www.sf-express.com/chn/en/waybill/waybill-detail/$N",
        "imile" to "https://www.imile.com/track/?waybillNo=$N",
        "speedpak" to "https://www.orangeconnex.com/tracking?language=en&trackingnumber=$N",
        "yanwen" to "https://track.yw56.com.cn/en/querydel?nums=$N",
        "sypost" to "https://www.sypost.net/search?orderNo=$N",
        "sfc" to "https://www.sendfromchina.com/track/track/track?tracknumbers=$N",
        "globalp" to "https://www.goglobalpost.com/track-detail/?t=$N",
        "aliex" to "https://global.cainiao.com/newDetail.htm?mailNoList=$N",
        "yun" to "https://www.yuntrack.com/parcelTracking?id=$N",
        "px" to "https://track.4px.com/#/result/0/$N",
        "landmark" to "https://track.landmarkglobal.com/?trck=$N",
        "ont" to "https://www.ontrac.com/tracking/?number=$N",
        "laser" to "https://www.ontrac.com/tracking/?number=$N",
        // Europe
        "dp" to "https://www.dhl.de/de/privatkunden/pakete-empfangen/verfolgen.html?piececode=$N",
        "dpr" to "https://www.dhl.de/de/privatkunden/pakete-empfangen/verfolgen.html?piececode=$N",
        "dpdpcode" to "https://tracking.dpd.de/status/en_US/parcel/$N",
        "dpdgpcode" to "https://tracking.dpd.de/status/en_US/parcel/$N",
        "dpdat" to "https://tracking.dpd.de/status/de_AT/parcel/$N",
        "her2mann" to "https://www.myhermes.de/empfangen/sendungsverfolgung/sendungsinformation#$N",
        "gelpcode" to "https://www.gel-express.de/de/sendungsverfolgung/?snr=$N",
        "quickpac" to "https://quickpac.ch/en/tracking/$N",
        "dpdpoland" to "https://tracktrace.dpd.com.pl/parcelDetails?typ=1&p1=$N",
        "hermes" to "https://www.myhermes.de/empfangen/sendungsverfolgung/sendungsinformation#$N",
        "gls" to "https://gls-group.com/GROUP/en/parcel-tracking?match=$N",
        "glsit" to "https://www.gls-italy.com/it/servizi-per-destinatari/ricerca-spedizione?match=$N",
        "bartol" to "https://vas.brt.it/vas/sped_det_show.hsm?referer=sped_numspe_par.htm&Nspediz=$N",
        "dpditpcode" to "https://vas.brt.it/vas/sped_det_show.hsm?referer=sped_numspe_par.htm&Nspediz=$N",
        "inpostit" to "https://inpost.it/trova-il-tuo-pacco?number=$N",
        "lp" to "https://www.laposte.fr/outils/suivre-vos-envois?code=$N",
        "dpdfrpcode" to "https://trace.dpd.fr/trace/$N",
        "chrono" to "https://www.chronopost.fr/tracking-no-cms/suivi-page?listeNumerosLT=$N",
        "tntp" to "https://jouw.postnl.nl/track-and-trace/$N",
        "bpost" to "https://track.bpost.cloud/btr/web/#/search?itemCode=$N&lang=en",
        "inpost" to "https://inpost.pl/sledzenie-przesylek?number=$N",
        "swiss" to "https://service.post.ch/ekp-web/ui/entry/search/$N",
        "at" to "https://www.post.at/s/sendungssuche?snr=$N",
        "postnord" to "https://www.postnord.se/en/our-tools/track-and-trace?shipmentId=$N",
        "se" to "https://www.postnord.se/en/our-tools/track-and-trace?shipmentId=$N",
        "dk" to "https://www.postnord.dk/en/varktojer/track-and-trace?shipmentId=$N",
        "bring" to "https://sporing.bring.no/sporing/$N",
        "nor" to "https://sporing.bring.no/sporing/$N",
        "posti" to "https://www.posti.fi/en/tracking#/lahetys/$N",
        "matka" to "https://www.matkahuolto.fi/seuranta?parcelNumber=$N",
        "ee" to "https://minu.omniva.ee/track/$N",
        "litva" to "https://www.post.lt/siuntu-sekimas?parcels=$N",
        "venipak" to "https://venipak.com/tracking/track/$N",
        "it" to "https://www.poste.it/cerca/index.html#/risultati-spedizioni/$N",
        "cor" to "https://www.correos.es/es/en/tools/tracker/items/details?tracking-number=$N",
        "chrexp" to "https://s.correosexpress.com/SeguimientoSinCP/search?shippingNumber=$N",
        "seur" to "https://www.seur.com/livetracking/?segOnlineIdentificador=$N",
        "asmred" to "https://gls-group.com/ES/es/recibir-paquetes/seguimiento-envio/?match=$N",
        "mrw" to "https://www.mrw.es/seguimiento_envios/MRW_resultados_consultas.asp?modo=nacional&envio=$N",
        "nacex" to "https://www.nacex.es/irSeguimiento.do?numero_albaran=$N",
        "tourline" to "https://www.cttexpress.com/localizador-de-envios/?sc=$N",
        "zel" to "https://www.zeleris.com/seguimiento_envio.aspx?id_seguimiento=$N",
        "inpespcode" to "https://inpost.es/seguimiento-del-envio/?parcelNumber=$N",
        "packeta" to "https://tracking.packeta.com/en/?id=$N",
        "ppl" to "https://www.ppl.cz/vyhledat-zasilku?shipmentId=$N",
        "ceska" to "https://www.postaonline.cz/trackandtrace/-/zasilka/cislo?parcelNumbers=$N",
        "slovak" to "https://tandt.posta.sk/en/items/$N",
        "poland" to "https://emonitoring.poczta-polska.pl/?numer=$N",
        "ctt" to "https://www.ctt.pt/feapl_2/app/open/objectSearch/objectSearch.jspx?objects=$N",
        "newp" to "https://novaposhta.ua/tracking/?cargo_number=$N",
        "ukr" to "https://track.ukrposhta.ua/?barcode=$N",
        "paczka" to "https://www.orlenpaczka.pl/sledz-paczke/?numer=$N",
        "hr" to "https://posiljka.posta.hr/en/tracking/trackingdata?barcode=$N",
        "econt" to "https://www.econt.com/services/track-shipment/$N",
        "geniki" to "https://www.taxydromiki.com/en/track/$N",
        "acs" to "https://www.acscourier.net/en/quick-access/non-registered-users/track-and-trace/?trackingNumbers=$N",
        "meest" to "https://t.meest-group.com/int/$N",
        "moldov" to "https://posta.md/ro/track-trace?barcode=$N",
        "malta" to "https://www.maltapost.com/tracking?barcode=$N",
        // Rest of the world
        "au" to "https://auspost.com.au/mypost/track/details/$N",
        "tntau" to "https://www.tnt.com/express/en_au/site/shipping-tools/tracking.html?searchType=con&cons=$N",
        "fastau" to "https://www.aramex.com.au/tools/track?l=$N",
        "fastnz" to "https://www.aramex.co.nz/tools/track?l=$N",
        "couple" to "https://www.couriersplease.com.au/tools-track/no/$N",
        "posthas" to "https://www.posthaste.co.nz/track?query=$N",
        "coup" to "https://www.nzpost.co.nz/tools/tracking/item/$N",
        "cp" to "https://www.canadapost-postescanada.ca/track-reperage/en#/details/$N",
        "puro" to "https://www.purolator.com/en/shipping/tracker?pin=$N",
        "canpar" to "https://www.canpar.com/en/tracking/track.htm?barcode=$N",
        "loom" to "https://www.loomisexpress.com/loomship/Track/TrackStatus?wbs=$N",
        "uniuni" to "https://www.uniuni.com/tracking/#tracking-detail?no=$N",
        "gso" to "https://gls-group.com/US/en/send-and-receive/track-a-parcel/?TrackingNumbers=$N",
        "intelc" to "https://intelcom.ca/en/track-your-package/?tracking-id=$N",
        "gobolt" to "https://galileo.gobolt.com/tracking/$N",
        "dynamex" to "https://direct.tfesg.com/finalmiletrack/Track?trackingNumber=$N", // TForce Final Mile
        "speedx" to "https://tracking.speedx.io/$N",
        "udsa" to "https://www.uniteddeliveryservice.com/packageTrack.php?tracking_number=$N",
        "apcpli" to "https://tracking.apc-pli.com/$N",
        "asendia" to "https://a1.asendiausa.com/tracking/?trackingnumber=$N",
        "veho" to "https://track.shipveho.com/#/trackingId/$N",
        // Latin America
        "estafe" to "https://www.estafeta.com/rastrear-envio?guias=$N",
        "corbra" to "https://rastreamento.correios.com.br/app/index.php?objetos=$N",
        "jp" to "https://trackings.post.japanpost.jp/services/srv/search/direct?reqCodeNo1=$N&locale=en",
        "yamato" to "https://toi.kuronekoyamato.co.jp/cgi-bin/tneko?number01=$N",
        "kor" to "https://service.epost.go.kr/trace.RetrieveEmsRigiTraceList.comm?POST_CODE=$N&displayHeader=N",
        "hk" to "https://www.hongkongpost.hk/en/mail_tracking/index.html?trackcode=$N",
        "sing" to "https://www.singpost.com/track-items?trackingid=$N",
        // Middle East
        "il" to "https://israelpost.co.il/en/itemtrace?itemcode=$N",
        "smsa" to "https://www.smsaexpress.com/trackingdetails?tracknumbers=$N",
        "thai" to "https://track.thailandpost.co.th/?trackNumber=$N",
        "kerry" to "https://th.kex-express.com/en/track/?track=$N",
        "malpos" to "https://tracking.pos.com.my/tracking/$N",
        "bluedart" to "https://www.bluedart.com/web/guest/trackdartresult?trackFor=0&trackNo=$N",
    )

    /** Parcel carrier codes that have a link (for tests). */
    internal val codes: Set<String> get() = templates.keys + amazonRetailDomains.keys

    /** The carrier's tracking page for [trackingNumber]; null if we don't know the carrier's site. */
    fun url(carrierCode: String, trackingNumber: String): String? {
        val code = carrierCode.lowercase()
        val number = CarrierDetector.withoutSpaces(trackingNumber).takeIf { it.isNotEmpty() } ?: return null
        amazonRetailDomains[code]?.let { domain ->
            val store = "https://www.$domain/gp"
            return if (amazonOrderNumber.matches(number)) "$store/your-account/order-details?orderID=$number" else "$store/css/order-history"
        }
        val template = templates[code] ?: return null
        return template.replace(N, URLEncoder.encode(number, "UTF-8"))
    }
}
