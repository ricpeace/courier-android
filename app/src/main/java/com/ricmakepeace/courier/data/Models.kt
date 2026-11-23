package com.ricmakepeace.courier.data

import org.json.JSONObject

/**
 * Parcel's status codes, as documented at parcelapp.net/help/api-view-deliveries.html.
 * [colorArgb] is the status's accent colour (0xAARRGGBB), shared by the screens and notifications.
 */
enum class DeliveryStatus(val code: Int, val label: String, val colorArgb: Int) {
    DELIVERED(0, "Delivered", 0xFF34C759.toInt()),
    FROZEN(1, "No recent updates", 0xFF8E8E93.toInt()),
    IN_TRANSIT(2, "In transit", 0xFF2F6BFF.toInt()),
    READY_FOR_PICKUP(3, "Ready for pickup", 0xFFAF52DE.toInt()),
    OUT_FOR_DELIVERY(4, "Out for delivery", 0xFFFF9500.toInt()),
    NOT_FOUND(5, "Waiting for carrier info", 0xFF8E8E93.toInt()),
    FAILED_ATTEMPT(6, "Delivery attempt failed", 0xFFFF3B30.toInt()),
    EXCEPTION(7, "Needs attention", 0xFFFF3B30.toInt()),
    INFO_RECEIVED(8, "Label created", 0xFF30B0C7.toInt());

    companion object {
        fun fromCode(code: Int) = entries.firstOrNull { it.code == code } ?: NOT_FOUND
    }
}

data class DeliveryEvent(
    val text: String,
    val date: String,
    val location: String?,
    val additional: String?,
)

data class Delivery(
    val carrierCode: String,
    val description: String,
    val status: DeliveryStatus,
    val trackingNumber: String,
    /** Newest first. */
    val events: List<DeliveryEvent>,
    val extraInformation: String?,
    val dateExpected: String?,
    val dateExpectedEnd: String?,
    val timestampExpected: Long?,
    val timestampExpectedEnd: Long?,
) {
    val id: String get() = "$carrierCode|$trackingNumber"
    val latestEvent: DeliveryEvent? get() = events.firstOrNull()

    /**
     * When Parcel expects it: the exact timestamp when there is one, otherwise the date text.
     * Parsed once per delivery (lists sort and redraw often); not part of equals/hashCode.
     */
    val expectedStart: DateParse.Parsed? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        timestampExpected?.let(DateParse::fromEpoch) ?: DateParse.parse(dateExpected)
    }

    val expectedEnd: DateParse.Parsed? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        timestampExpectedEnd?.let(DateParse::fromEpoch) ?: DateParse.parse(dateExpectedEnd)
    }
}

data class Carrier(
    val code: String,
    val name: String,
    val otherNames: List<String>,
    /** 0 = nothing extra, 1 = postcode, 2 = email, other values = carrier-specific. */
    val extraRequired: Int,
) {
    val showsPostcode get() = extraRequired != 0 && extraRequired != 2
    val showsEmail get() = extraRequired != 0 && extraRequired != 1
    val requiresPostcode get() = extraRequired == 1
    val requiresEmail get() = extraRequired == 2
}

data class NewDelivery(
    val trackingNumber: String,
    val carrierCode: String,
    val description: String,
    val postcode: String?,
    val email: String?,
    val sendPushConfirmation: Boolean,
)

internal fun JSONObject.stringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).trim().takeIf { it.isNotEmpty() } else null

internal fun JSONObject.longOrNull(key: String): Long? =
    if (has(key) && !isNull(key)) optLong(key, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE } else null

fun parseDeliveries(json: String): List<Delivery> {
    val arr = JSONObject(json).optJSONArray("deliveries") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::parseDelivery) }
}

private fun parseDelivery(o: JSONObject): Delivery {
    val arr = o.optJSONArray("events")
    val events = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
        arr.optJSONObject(i)?.let { e ->
            DeliveryEvent(
                text = Dates.friendlyDatesIn(e.optString("event")),
                date = e.optString("date"),
                location = e.stringOrNull("location"),
                additional = e.stringOrNull("additional"),
            )
        }
    }
    // Make sure the newest event is first, whatever order the carrier supplied.
    val parsedDates = events.map { DateParse.parse(it.date)?.dateTime }
    val ordered = when {
        events.size < 2 -> events
        parsedDates.all { it != null } -> events.zip(parsedDates).sortedByDescending { it.second }.map { it.first }
        else -> {
            // Some dates are in an unknown format: keep the carrier's order, but flip it
            // if the dates we can read show it runs oldest-first.
            val known = parsedDates.filterNotNull()
            if (known.size >= 2 && known.first() < known.last()) events.reversed() else events
        }
    }

    val tracking = o.optString("tracking_number")
    return Delivery(
        carrierCode = o.optString("carrier_code"),
        description = o.optString("description").ifBlank { tracking },
        status = DeliveryStatus.fromCode(o.optInt("status_code", DeliveryStatus.NOT_FOUND.code)),
        trackingNumber = tracking,
        events = ordered,
        extraInformation = o.stringOrNull("extra_information"),
        dateExpected = o.stringOrNull("date_expected"),
        dateExpectedEnd = o.stringOrNull("date_expected_end"),
        timestampExpected = o.longOrNull("timestamp_expected"),
        timestampExpectedEnd = o.longOrNull("timestamp_expected_end"),
    )
}

fun parseCarriers(json: String): List<Carrier> {
    val root = JSONObject(json)
    return root.keys().asSequence().mapNotNull { code ->
        val c = root.optJSONObject(code) ?: return@mapNotNull null
        val variations = c.optJSONObject("name_variations")?.let { v ->
            v.keys().asSequence().map { v.optString(it) }.filter { it.isNotBlank() }.toList()
        } ?: emptyList()
        Carrier(code, c.optString("name", code), variations, c.optInt("extra_required", 0))
    }.sortedBy { it.name.lowercase() }.toList()
}
