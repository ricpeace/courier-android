package com.ricmakepeace.courier.data

/**
 * What the delivery screen says the user can do when the carrier couldn't deliver, or something is
 * wrong: the card above the history. Carriers' own wording often points at buttons on their site
 * ("To book a redelivery, please choose an option below"), which Courier can't show, so this says
 * where those options are and, with [action], links there (the carrier's tracking page, [TrackingLinks]).
 * The card shows only while Parcel's status says so, and goes when the status moves on.
 */
data class NextStep(
    val title: String,
    val body: String,
    /** The button's words; null when Courier has no link to the carrier's site. */
    val action: String?,
)

object NextSteps {

    /** The card for [d], or null when there's nothing to do. [carrierName] is Parcel's name for the carrier. */
    fun forDelivery(d: Delivery, carrierName: String?, hasLink: Boolean): NextStep? {
        val name = carrierName?.trim()?.takeIf { it.isNotEmpty() }
        return when (d.status) {
            DeliveryStatus.FAILED_ATTEMPT -> NextStep(
                title = "${name ?: "The carrier"} couldn't deliver this",
                body = if (hasLink) {
                    "Book a redelivery, or choose another way to get it, on ${possessive(name)} website."
                } else {
                    "To rearrange it, use the card they left, or the carrier's own app or website. " +
                        "Courier doesn't have a link for this carrier."
                },
                action = "Rearrange delivery".takeIf { hasLink },
            )
            DeliveryStatus.EXCEPTION -> NextStep(
                title = "There's a problem with this delivery",
                body = if (hasLink) {
                    "${name ?: "The carrier"} may need something from you. Its website has the details."
                } else {
                    "${name ?: "The carrier"} may need something from you. Check the carrier's own app or website."
                },
                action = (if (name != null) "See what $name says" else "See what the carrier says").takeIf { hasLink },
            )
            else -> null
        }
    }

    /** The words on a failed-attempt notification's button to the carrier's page; null for other alerts. */
    fun notificationAction(d: Delivery, hasLink: Boolean): String? =
        "Rearrange delivery".takeIf { hasLink && d.status == DeliveryStatus.FAILED_ATTEMPT }

    private fun possessive(name: String?): String = when {
        name == null -> "the carrier's"
        // "DHL Parcels' website", but "UPS's website".
        name.endsWith("s") -> "$name'"
        else -> "$name's"
    }
}
