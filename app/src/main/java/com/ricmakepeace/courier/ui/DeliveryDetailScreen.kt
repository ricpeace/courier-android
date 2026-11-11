package com.ricmakepeace.courier.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryEvent
import com.ricmakepeace.courier.data.DeliveryStatus
import kotlinx.coroutines.launch

/** Longer histories show this many updates, newest first, until "Show all" is tapped. */
private const val HISTORY_PREVIEW = 3

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeliveryDetailScreen(
    delivery: Delivery?,
    carrierName: String?,
    /** Null hides the bell (notifications are off for the whole app). */
    notificationsOn: Boolean?,
    onNotificationsChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    /** On-device AI is on and confirmed ready. False shows the screen exactly as without it. */
    aiAvailable: Boolean = false,
    /** Plain-English summary of the latest events, or null if the AI couldn't give one. */
    explainStatus: suspend (Delivery) -> String? = { null },
) {
    val stops = rememberRouteStops(delivery?.events.orEmpty())
    // Kept here, not in the list item, so scrolling away and back keeps the answer.
    // A new event clears it; a failure hides the chip for this delivery.
    var explanation by remember(delivery?.id, delivery?.latestEvent) { mutableStateOf<String?>(null) }
    var explaining by remember(delivery?.id, delivery?.latestEvent) { mutableStateOf(false) }
    var explainFailed by remember(delivery?.id) { mutableStateOf(false) }
    var showAllHistory by rememberSaveable(delivery?.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    // The name is the heading at the top of the list; the bar shows it only once that has scrolled away.
    val headerGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    if (headerGone && delivery != null) {
                        Text(delivery.description, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (delivery != null && notificationsOn != null) {
                        IconToggleButton(
                            checked = notificationsOn,
                            onCheckedChange = { on ->
                                onNotificationsChange(on)
                                onMessage(if (on) "Notifications on for this delivery" else "Notifications muted for this delivery")
                            },
                        ) {
                            Icon(
                                if (notificationsOn) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff,
                                contentDescription = "Notifications for this delivery",
                            )
                        }
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        if (delivery == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("This delivery is no longer in Parcel's list.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }
        val context = LocalContext.current
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 32.dp),
        ) {
            item(key = "header") {
                Header(
                    delivery,
                    carrierName ?: delivery.carrierCode,
                    onCopy = {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("Tracking number", delivery.trackingNumber))
                        // Android 13+ shows its own "copied" confirmation.
                        if (Build.VERSION.SDK_INT < 33) onMessage("Tracking number copied")
                    },
                )
            }
            if (aiAvailable && delivery.events.isNotEmpty() && !explainFailed) {
                item(key = "explain") {
                    val text = explanation
                    if (text != null) {
                        ExplanationCard(text)
                    } else {
                        AssistChip(
                            onClick = {
                                explaining = true
                                scope.launch {
                                    val answer = explainStatus(delivery)
                                    explaining = false
                                    if (answer != null) {
                                        explanation = answer
                                    } else {
                                        explainFailed = true
                                        onMessage("Couldn't explain this one right now.")
                                    }
                                }
                            },
                            enabled = !explaining,
                            label = { Text(if (explaining) "Explaining…" else "Explain status") },
                            leadingIcon = {
                                if (explaining) {
                                    CircularProgressIndicator(Modifier.size(AssistChipDefaults.IconSize), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(AssistChipDefaults.IconSize), tint = MaterialTheme.colorScheme.primary)
                                }
                            },
                            modifier = Modifier.padding(start = 16.dp, top = 8.dp),
                        )
                    }
                }
            }

            item(key = "history-heading") { HiddenHeading("Tracking history") }
            val events = delivery.events
            if (events.isEmpty()) {
                item(key = "history-empty") {
                    TonalCard {
                        Text(
                            "No tracking information yet. Parcel will fill this in once the carrier has details.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                // A short history shows in full; hiding just one update behind a button isn't worth it.
                val collapsed = !showAllHistory && events.size > HISTORY_PREVIEW + 1
                val shown = if (collapsed) events.take(HISTORY_PREVIEW) else events
                val cards = shown.size + if (collapsed) 1 else 0
                itemsIndexed(shown) { i, event ->
                    // One card for the whole history, so the line runs unbroken from stop to stop.
                    GroupCard(index = i, count = cards, joined = true) {
                        TimelineRow(event, isFirst = i == 0, isLast = i == shown.lastIndex, accent = delivery.status.color)
                    }
                }
                if (collapsed) {
                    item(key = "history-more") {
                        GroupCard(index = cards - 1, count = cards, joined = true) {
                            TextButton(
                                onClick = { showAllHistory = true },
                                modifier = Modifier.padding(start = 36.dp, bottom = 4.dp),
                            ) { Text("Show all ${events.size} updates") }
                        }
                    }
                }
            }

            if (stops.isNotEmpty()) {
                item(key = "map-heading") { HiddenHeading("Route map") }
                item(key = "map") { DeliveryMapCard(delivery, stops) }
            }
        }
    }
}

/**
 * Space between sections that is also a heading for TalkBack only: the sections are obvious by
 * sight, but screen-reader users can still jump between them.
 */
@Composable
private fun HiddenHeading(text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .semantics {
                heading()
                contentDescription = text
            },
    )
}

@Composable
private fun ExplanationCard(text: String) {
    TonalCard(Modifier.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Text(
                "Summary · on-device AI, may be wrong",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Name, status, expected date, then tracking number and carrier, as plain text under the top bar. */
@Composable
private fun Header(d: Delivery, carrier: String, onCopy: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(d.description, style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(d.status.color, CircleShape))
            Text(
                d.status.label,
                style = MaterialTheme.typography.titleMedium,
                color = d.status.color,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        val sub = if (d.status == DeliveryStatus.DELIVERED) {
            d.latestEvent?.date?.takeIf { it.isNotBlank() }?.let { "Delivered ${Dates.eventDate(it)}" }
        } else {
            Dates.expectedText(d)
        }
        if (sub != null) {
            Text(
                sub,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    d.trackingNumber,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f, fill = false),
                )
                IconButton(onClick = onCopy) {
                    Icon(
                        Icons.Rounded.ContentCopy, "Copy tracking number",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                carrier,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.padding(start = 8.dp).widthIn(max = 160.dp),
            )
        }
        d.extraInformation?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** One update: date and time, then the place (if known), then what happened, on the timeline line. */
@Composable
private fun TimelineRow(event: DeliveryEvent, isFirst: Boolean, isLast: Boolean, accent: Color) {
    val line = MaterialTheme.colorScheme.outlineVariant
    val dot = MaterialTheme.colorScheme.outline
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(start = 16.dp, end = 16.dp, top = if (isFirst) 8.dp else 0.dp, bottom = if (isLast) 8.dp else 0.dp),
    ) {
        Box(
            Modifier
                .width(20.dp)
                .fillMaxHeight()
                .drawBehind {
                    val x = size.width / 2
                    val y = 20.dp.toPx() // middle of the first line (the date)
                    val stroke = 2.dp.toPx()
                    if (!isFirst) drawLine(line, Offset(x, 0f), Offset(x, y), stroke)
                    if (!isLast) drawLine(line, Offset(x, y), Offset(x, size.height), stroke)
                    if (isFirst) {
                        drawCircle(accent.copy(alpha = 0.25f), radius = 9.dp.toPx(), center = Offset(x, y))
                        drawCircle(accent, radius = 5.5.dp.toPx(), center = Offset(x, y))
                    } else {
                        drawCircle(dot, radius = 4.dp.toPx(), center = Offset(x, y))
                    }
                },
        )
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 12.dp, bottom = 12.dp)) {
            event.date.takeIf { it.isNotBlank() }?.let {
                Text(
                    Dates.eventDate(it),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            event.location?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                event.text.ifBlank { "Update" },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isFirst) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.padding(top = 2.dp),
            )
            event.additional?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}
