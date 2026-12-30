package com.ricmakepeace.courier.widget

import com.ricmakepeace.courier.data.NextSteps
import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.DateParse
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.Digest
import com.ricmakepeace.courier.data.SavedDigest
import com.ricmakepeace.courier.data.spokenText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * One delivery as a widget row. [name] and [update] may be AI-shortened; [description] (for TalkBack)
 * has the full texts, each led by the shortened one when that's what is shown ([spokenText]).
 */
data class WidgetRow(
    val id: String,
    val name: String,
    val update: String,
    val status: DeliveryStatus,
    /** "Today", "Mon", "Until Thu", "20 Nov"; null when Parcel doesn't know. */
    val whenShort: String?,
    val description: String,
)

/** "+2" with its spoken form, for deliveries that don't fit. */
data class MoreLabel(val text: String, val spoken: String)

/** What the widget shows, worked out from the saved data by [WidgetModels.build]. */
sealed interface WidgetModel {
    /** No API key: the widget asks to connect. */
    data object NotConnected : WidgetModel

    /** Parcel refused the saved key: what's on hand may be stale, so the widget says that instead. */
    data object KeyRejected : WidgetModel

    data class Connected(
        /** Every delivery on the way, soonest first; each size shows as many as fit. */
        val active: List<WidgetRow>,
        /** When the data was last loaded from Parcel ("10:42", "yesterday", "12 Nov"); null if never. */
        val updated: String?,
        /** The AI digest, only when it was written for exactly these deliveries today. */
        val digest: String?,
        /** "1 delivered today" / "2 delivered yesterday", if any. */
        val deliveredRecently: String?,
        /** The most recent delivered one, for the "nothing on the way" state. */
        val lastDelivered: WidgetRow?,
        /** Never loaded from Parcel yet (just connected): the app has to be opened once. */
        val neverLoaded: Boolean,
    ) : WidgetModel {
        /**
         * The large widget's header line when it shows [shownRows] rows: "4 on the way · updated
         * 10:42". While the footer holds the digest, the count of rows that didn't fit goes here
         * ("6 on the way · +2 more · updated 10:42").
         */
        fun subtitle(shownRows: Int): String {
            val more = (active.size - shownRows).takeIf { it > 0 && digest != null }?.let { "+$it more" }
            val parts = listOfNotNull(
                active.size.takeIf { it > 0 }?.let { "$it on the way" },
                more,
                updated?.let { "updated $it" },
            )
            return parts.joinToString(" · ").ifEmpty { "Not updated yet" }.replaceFirstChar { it.uppercaseChar() }
        }

        /**
         * The large widget's footer when it shows [shownRows] rows: the digest if there is one,
         * else "+2 more" and/or "1 delivered yesterday"; null when there's nothing to say.
         */
        /** How many deliveries on the way don't fit when [shownRows] are shown. */
        fun moreCount(shownRows: Int): Int = (active.size - shownRows).coerceAtLeast(0)

        /**
         * The medium widget's "+2" in its last row, when [shownRows] don't show them all, with what
         * TalkBack reads for it ("2 more deliveries"); null when everything fits.
         */
        fun moreLabel(shownRows: Int): MoreLabel? = moreCount(shownRows).takeIf { it > 0 }?.let {
            MoreLabel("+$it", if (it == 1) "1 more delivery" else "$it more deliveries")
        }

        fun footer(shownRows: Int): String? =
            digest ?: listOfNotNull(
                (active.size - shownRows).takeIf { it > 0 }?.let { "+$it more" },
                deliveredRecently,
            ).joinToString(" · ").ifEmpty { null }
    }
}

/** Everything the widget reads, already loaded; [build] is pure so it can be tested. */
data class WidgetInput(
    val connected: Boolean,
    val deliveries: List<Delivery>,
    /** AI-shortened names and updates (original → short); empty while the AI is off. */
    val shortTexts: Map<String, String>,
    /** The saved digest; null while the AI is off or none was written. */
    val digest: SavedDigest?,
    val lastUpdated: Long,
    val nowMillis: Long,
    val zone: ZoneId,
    /** The clock time in the user's format (12/24 h). */
    val formatTime: (LocalTime) -> String,
    /** Parcel refused the saved API key (see [com.ricmakepeace.courier.data.DeliveryRepository.keyRejected]). */
    val keyRejected: Boolean = false,
)

object WidgetModels {

    fun build(input: WidgetInput): WidgetModel {
        if (!input.connected) return WidgetModel.NotConnected
        if (input.keyRejected) return WidgetModel.KeyRejected
        val today = Instant.ofEpochMilli(input.nowMillis).atZone(input.zone).toLocalDate()
        val active = Digest.activeInOrder(input.deliveries, today)
        val delivered = input.deliveries.filter { it.status == DeliveryStatus.DELIVERED }

        val digest = input.digest
            ?.takeIf { it.text.isNotBlank() && it.fingerprint == Digest.fingerprint(input.deliveries, today, input.shortTexts) }
            ?.text

        return WidgetModel.Connected(
            active = active.map { row(it, input.shortTexts, today) },
            updated = input.lastUpdated.takeIf { it > 0 }?.let {
                Dates.shortMoment(Instant.ofEpochMilli(it).atZone(input.zone).toLocalDateTime(), today, input.formatTime)
            },
            digest = digest,
            deliveredRecently = deliveredRecently(delivered, today),
            lastDelivered = delivered.maxByOrNull { deliveredAt(it) ?: Long.MIN_VALUE }?.let { row(it, input.shortTexts, today) },
            neverLoaded = input.lastUpdated == 0L && input.deliveries.isEmpty(),
        )
    }

    internal fun row(d: Delivery, shortTexts: Map<String, String>, today: LocalDate): WidgetRow {
        val status = NextSteps.shownStatus(d)
        val update = d.latestEvent?.text?.takeIf { it.isNotBlank() } ?: status.label
        val whenText = Dates.shortWhen(d, today)
        val name = shortTexts[d.description] ?: d.description
        val shownUpdate = shortTexts[update] ?: update
        val description = listOfNotNull(
            spokenText(name, d.description),
            status.label,
            whenText?.spoken?.replaceFirstChar { it.uppercaseChar() },
            update.takeIf { it != status.label }?.let { spokenText(shownUpdate, it) },
        ).joinToString(". ")
        return WidgetRow(
            id = d.id,
            name = name,
            update = shownUpdate,
            status = status,
            whenShort = whenText?.short,
            description = description,
        )
    }

    private fun deliveredRecently(delivered: List<Delivery>, today: LocalDate): String? {
        val days = delivered.mapNotNull { DateParse.parse(it.latestEvent?.date)?.dateTime?.toLocalDate() }
        val onToday = days.count { it == today }
        if (onToday > 0) return "$onToday delivered today"
        val onYesterday = days.count { it == today.minusDays(1) }
        return if (onYesterday > 0) "$onYesterday delivered yesterday" else null
    }

    /** When the latest event happened, as a sortable number (local time); null when unreadable. */
    private fun deliveredAt(d: Delivery): Long? =
        DateParse.parse(d.latestEvent?.date)?.dateTime?.let { it.toLocalDate().toEpochDay() * 86_400 + it.toLocalTime().toSecondOfDay() }
}
