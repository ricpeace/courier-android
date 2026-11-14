package com.ricmakepeace.courier.widget

import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryEvent
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.Digest
import com.ricmakepeace.courier.data.SavedDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Made-up deliveries for the widget picker's preview, dated around today. Never the user's own. */
internal object WidgetPreviewData {

    fun model(now: LocalDateTime = LocalDateTime.now(), zone: ZoneId = ZoneId.systemDefault()): WidgetModel {
        val today = now.toLocalDate()
        val deliveries = deliveries(today)
        val nowMillis = now.atZone(zone).toInstant().toEpochMilli()
        return WidgetModels.build(
            WidgetInput(
                connected = true,
                deliveries = deliveries,
                shortTexts = emptyMap(),
                digest = SavedDigest(Digest.fingerprint(deliveries, today, emptyMap()), "Shoes arrive today; grinder ready for pickup"),
                lastUpdated = nowMillis - 12 * 60_000L,
                nowMillis = nowMillis,
                zone = zone,
                formatTime = { it.format(DateTimeFormatter.ofPattern("HH:mm")) },
            ),
        )
    }

    private fun deliveries(today: LocalDate): List<Delivery> {
        fun d(name: String, status: DeliveryStatus, update: String, expected: LocalDate?, end: LocalDate? = null, eventDay: LocalDate = today) =
            Delivery(
                carrierCode = "preview",
                description = name,
                status = status,
                trackingNumber = name,
                events = listOf(DeliveryEvent(update, "$eventDay 08:15", null, null)),
                extraInformation = null,
                dateExpected = expected?.toString(),
                dateExpectedEnd = end?.toString(),
                timestampExpected = null,
                timestampExpectedEnd = null,
            )
        return listOf(
            d("Running shoes", DeliveryStatus.OUT_FOR_DELIVERY, "Out for delivery with your driver", today),
            d("Coffee grinder", DeliveryStatus.READY_FOR_PICKUP, "Ready to collect from the locker", today.minusDays(1), today.plusDays(3)),
            d("Paperback books", DeliveryStatus.IN_TRANSIT, "Arrived at the regional hub", today.plusDays(2)),
            d("Phone case", DeliveryStatus.INFO_RECEIVED, "Label created by the seller", today.plusDays(8)),
            d("Desk lamp", DeliveryStatus.DELIVERED, "Delivered to your front door", null, eventDay = today.minusDays(1)),
        )
    }
}
