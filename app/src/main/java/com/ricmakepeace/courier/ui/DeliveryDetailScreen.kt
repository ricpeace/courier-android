package com.ricmakepeace.courier.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryEvent
import com.ricmakepeace.courier.data.DeliveryStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeliveryDetailScreen(
    delivery: Delivery?,
    carrierName: String?,
    /** Null hides the switch (notifications are off for the whole app). */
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
    val scope = rememberCoroutineScope()
    // Pinned, not collapsing: the header card below already shows the full description in large type.
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(delivery?.description ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(onBack) },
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
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 32.dp),
        ) {
            item { Header(delivery) }
            if (aiAvailable && delivery.events.isNotEmpty() && !explainFailed) {
                item(key = "explain") {
                    val text = explanation
                    if (text != null) {
                        ExplanationCard(text)
                    } else {
                        Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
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
                            )
                        }
                    }
                }
            }
            if (stops.isNotEmpty()) item(key = "map") { DeliveryMapCard(delivery, stops) }

            item { SectionTitle("Details") }
            val rows = buildList<Pair<String, String>> {
                add("Carrier" to (carrierName ?: delivery.carrierCode))
                add("Tracking number" to delivery.trackingNumber)
                delivery.extraInformation?.let { add("Extra info" to it) }
            }
            itemsIndexed(rows) { i, (label, value) ->
                GroupCard(index = i, count = rows.size) {
                    // Value first, label under it, as in Contacts.
                    ListRow(
                        headline = value,
                        supporting = label,
                        trailing = if (label == "Tracking number") {
                            {
                                IconButton(onClick = {
                                    context.getSystemService(ClipboardManager::class.java)
                                        .setPrimaryClip(ClipData.newPlainText("Tracking number", value))
                                    // Android 13+ shows its own "copied" confirmation.
                                    if (Build.VERSION.SDK_INT < 33) onMessage("Tracking number copied")
                                }) {
                                    Icon(Icons.Rounded.ContentCopy, "Copy tracking number")
                                }
                            }
                        } else null,
                    )
                }
            }

            if (notificationsOn != null) {
                item {
                    Spacer(Modifier.height(16.dp))
                    GroupCard(index = 0, count = 1) {
                        SwitchListRow(
                            headline = "Notifications",
                            supporting = if (notificationsOn) "Updates about this delivery" else "Muted for this delivery",
                            checked = notificationsOn,
                            onCheckedChange = onNotificationsChange,
                        )
                    }
                }
            }

            item { SectionTitle("Tracking history") }
            if (delivery.events.isEmpty()) {
                item {
                    TonalCard {
                        Text(
                            "No tracking information yet. Parcel will fill this in once the carrier has details.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                val events = delivery.events
                itemsIndexed(events) { i, event ->
                    // One card for the whole history, so the line runs unbroken from stop to stop.
                    GroupCard(index = i, count = events.size, joined = true) {
                        TimelineRow(event, isFirst = i == 0, isLast = i == events.lastIndex, accent = delivery.status.color)
                    }
                }
            }
        }
    }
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

@Composable
private fun Header(d: Delivery) {
    TonalCard {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StatusIcon(d.status, size = 64.dp)
            Text(
                d.description,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(
                d.status.label,
                style = MaterialTheme.typography.titleMedium,
                color = d.status.color,
                modifier = Modifier.padding(top = 4.dp),
            )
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
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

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
                    val y = 21.dp.toPx()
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
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 11.dp, bottom = 11.dp)) {
            Text(
                event.text.ifBlank { "Update" },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isFirst) FontWeight.SemiBold else FontWeight.Normal,
            )
            val meta = listOfNotNull(event.location, event.date.takeIf { it.isNotBlank() }?.let(Dates::eventDate))
            if (meta.isNotEmpty()) {
                Text(
                    meta.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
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
