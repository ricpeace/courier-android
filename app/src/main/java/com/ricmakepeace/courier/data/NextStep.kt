package com.ricmakepeace.courier.data

/**
 * What the delivery screen says the user can do when the carrier couldn't deliver, or something is
 * wrong: the card above the history. Carriers' own wording often points at buttons on their site
 * ("To book a redelivery, please choose an option below"), which Courier can't show, so this says
 * where those options are and, with [action], links there (the carrier's tracking page, [TrackingLinks]).
 * The card shows while Parcel's status says so, or while the newest update's wording says a delivery
 * was missed ([looksMissed]), and goes when they move on, or when the newest update says a
 * redelivery is booked.
 */
data class NextStep(
    val title: String,
    val body: String,
    /** The button's words; null when Courier has no link to the carrier's site. */
    val action: String?,
)

object NextSteps {

    /**
     * A carrier's words for a missed delivery. Parcel doesn't always change the status: on 11 Dec
     * 2026 Ric's Royal Mail parcel was still "In transit" under "Sorry, we tried to deliver your
     * parcel … To book a redelivery, please choose an option below." Specific phrases only, so
     * "we'll try to deliver tomorrow" or "due for delivery today" don't count.
     */
    private val MISSED_WORDING = Regex(
        "\\b(?:tried to deliver|attempted (?:to deliver|delivery)|" +
            "delivery (?:attempt )?(?:was )?(?:attempted|unsuccessful|failed|not possible)|delivery attempt made|" +
            "(?:unsuccessful|failed) delivery|" +
            "missed you|left (?:you )?a card|carded|(?:book|arrange|request) (?:a |your )?redelivery|" +
            "(?:couldn['’]t|could not) (?:deliver|be delivered)|(?:unable|failed) to deliver|" +
            "(?:(?:was|were|has|have)n['’]t|not)(?: been)? able to deliver|" +
            "you (?:were|weren['’]t) (?:out|in|home|at home|available)|" +
            "(?:customer|recipient|addressee|receiver|consignee) (?:was |is )?(?:not (?:in|home|at home|available)|out|absent|unavailable)|" +
            "(?:no one|no-one|nobody) (?:was )?(?:home|at home|in|available))\\b",
        RegexOption.IGNORE_CASE,
    )

    /** What might happen, not what did: "If we're unable to deliver, we'll leave it with a neighbour." */
    private val CONDITION = Regex("\\b(?:if|in case|should|unless)\\b", RegexOption.IGNORE_CASE)

    /**
     * A carrier's words for a redelivery that's already booked, or another choice already made. On
     * 11 Dec 2026 Ric's Royal Mail parcel moved on to "As requested, we'll arrange a Redelivery for
     * your item on Sat 12 Dec", which also contains "arrange a redelivery", so this is checked first.
     */
    private val REBOOKED_WORDING = Regex(
        "\\b(?:as requested|" +
            "redelivery (?:has been |is |was )?(?:booked|scheduled|arranged|confirmed|requested)|" +
            "(?:booked|scheduled|arranged|confirmed|requested) (?:a |your )?redelivery|" +
            "(?:we['’]ll|we will|we['’]re going to|we are going to) (?:arrange|book|make|attempt) (?:a |your )?redelivery|" +
            "(?:will be|being) redelivered|(?:we['’]ll|we will) (?:try|deliver) again|" +
            "(?:we['’]ll|we will) (?:redeliver|re-?attempt|try to deliver (?:it )?again|attempt (?:to deliver|delivery) again))\\b",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Whether [d] was missed and not yet rearranged: Parcel says so, or its newest update's wording
     * does (and Parcel doesn't say delivered, or that there's a problem, which has its own card),
     * unless the newest update says a redelivery is booked. Parcel can keep "failed attempt" after that.
     */
    fun looksMissed(d: Delivery): Boolean {
        val latest = d.latestEvent?.text.orEmpty()
        if (saysRebooked(latest)) return false
        return when (d.status) {
            DeliveryStatus.FAILED_ATTEMPT -> true
            DeliveryStatus.DELIVERED, DeliveryStatus.EXCEPTION -> false
            else -> saysMissed(latest)
        }
    }

    internal fun saysMissed(text: String): Boolean = !saysRebooked(text) &&
        MISSED_WORDING.findAll(text).any { m ->
            // Only the sentence's own "if": "Sorry we missed you. If you were expecting…" is still a miss.
            val sentence = text.substring(0, m.range.first).substringAfterLast(". ")
            !CONDITION.containsMatchIn(sentence)
        }

    /**
     * The status to show for [d] where Parcel's can lag behind the carrier's words: a missed delivery
     * reads as one while Parcel still says "In transit".
     */
    fun shownStatus(d: Delivery): DeliveryStatus = if (looksMissed(d)) DeliveryStatus.FAILED_ATTEMPT else d.status

    internal fun saysRebooked(text: String): Boolean = REBOOKED_WORDING.containsMatchIn(text)

    /** Where in [text] the words for a booked redelivery start; null when there are none. */
    internal fun rebookedAt(text: String): Int? = REBOOKED_WORDING.find(text)?.range?.first

    /** The card for [d], or null when there's nothing to do. [carrierName] is Parcel's name for the carrier. */
    fun forDelivery(d: Delivery, carrierName: String?, hasLink: Boolean): NextStep? {
        val name = carrierName?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            looksMissed(d) -> NextStep(
                title = "${name ?: "The carrier"} couldn't deliver this",
                body = if (hasLink) {
                    "Book a redelivery, or choose another way to get it, on ${possessive(name)} website."
                } else {
                    "To rearrange it, use the card they left, or the carrier's own app or website. " +
                        "Courier doesn't have a link for this carrier."
                },
                action = "Rearrange delivery".takeIf { hasLink },
            )
            d.status == DeliveryStatus.EXCEPTION -> NextStep(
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

    /** "Choose an option below", "using the button below": about the carrier's own page, not Courier. */
    private val POINTS_BELOW = Regex(
        "\\b(?:options?|buttons?|links?|choices?|choose|select|click|tap)\\b[^.!?]*\\bbelow\\b|\\bbelow (?:options?|buttons?|links?)\\b",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The link under [update] when its wording points at something only the carrier's page has; null
     * otherwise. [update] stays as the carrier wrote it.
     */
    fun linkUnder(update: String, carrierName: String?, hasLink: Boolean): String? =
        "See the options on ${possessive(carrierName?.trim()?.takeIf { it.isNotEmpty() })} website"
            .takeIf { hasLink && POINTS_BELOW.containsMatchIn(update) }

    /** The words on a missed delivery's notification button to the carrier's page; null for other alerts. */
    fun notificationAction(d: Delivery, hasLink: Boolean): String? =
        "Rearrange delivery".takeIf { hasLink && looksMissed(d) }

    private fun possessive(name: String?): String = when {
        name == null -> "the carrier's"
        // "DHL Parcels' website", but "UPS's website".
        name.endsWith("s") -> "$name'"
        else -> "$name's"
    }
}
