package com.ricmakepeace.courier.ui

import com.ricmakepeace.courier.data.MapRoute
import androidx.compose.ui.unit.IntOffset
import androidx.compose.material3.IconButtonDefaults
import com.ricmakepeace.courier.data.NextSteps
import com.ricmakepeace.courier.data.NextStep
import androidx.compose.material.icons.rounded.Error
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryEvent
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.ScanZones
import com.ricmakepeace.courier.data.TrackingLinks
import java.time.ZoneId
import kotlinx.coroutines.launch

/** Longer histories show this many updates, newest first, until "Show all" is tapped ("Show fewer" undoes it). */
private const val HISTORY_PREVIEW = 3

/** The list position of the tracking history's (hidden) heading: just after the header. */
private const val HISTORY_ITEM = 1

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
    /** The AI-shortened name, if there is one: the top bar uses it when the full name won't fit. */
    shortName: String? = null,
) {
    val stops = rememberRouteStops(delivery?.events.orEmpty())
    val scanZones = remember(delivery) { delivery?.let(ScanZones::of).orEmpty() }
    var showAllHistory by rememberSaveable(delivery?.id) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // The name is the heading at the top of the list; the bar shows it only once that has scrolled away.
    val headerGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    if (headerGone && delivery != null) {
                        FittingText(delivery.description, shortName)
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    val trackingUrl = delivery?.let { TrackingLinks.url(it.carrierCode, it.trackingNumber) }
                    if (trackingUrl != null) {
                        val uri = LocalUriHandler.current
                        IconButton(shapes = IconButtonDefaults.shapes(), onClick = {
                            // Opens the browser, or the carrier's own app if it handles the link.
                            if (runCatching { uri.openUri(trackingUrl) }.isFailure) onMessage("Couldn't open a browser")
                        }) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Track on ${carrierName ?: "the carrier's"} website",
                            )
                        }
                    }
                    if (delivery != null && notificationsOn != null) {
                        // "On" means muted: the button fills in and turns into a rounded square, so a
                        // muted delivery stands out, and TalkBack hears "Mute this delivery, checked".
                        IconToggleButton(
                            checked = !notificationsOn,
                            onCheckedChange = { muted ->
                                onNotificationsChange(!muted)
                                onMessage(if (muted) "Notifications muted for this delivery" else "Notifications on for this delivery")
                            },
                            shapes = IconButtonDefaults.toggleableShapes(),
                            colors = IconButtonDefaults.iconToggleButtonColors(
                                checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ),
                        ) {
                            Icon(
                                if (notificationsOn) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff,
                                contentDescription = "Mute this delivery",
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
        val uri = LocalUriHandler.current
        val trackingLink = TrackingLinks.url(delivery.carrierCode, delivery.trackingNumber)
        val openTrackingPage: () -> Unit = {
            if (trackingLink != null && runCatching { uri.openUri(trackingLink) }.isFailure) onMessage("Couldn't open a browser")
        }
        BoxWithConstraints {
            // On a tablet the history would otherwise run the whole width of the pane. Phones,
            // even on their side, keep the full width they always had.
            val side = if (LocalTwoPane.current) sideInset(maxWidth, ReadingMaxWidth) else 0.dp
            // "Show all updates" fades the extra updates in and slides what's below them down,
            // with the theme's springs (and back again for "Show fewer").
            val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            val move = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = side,
                    top = padding.calculateTopPadding(),
                    end = side,
                    bottom = padding.calculateBottomPadding() + 32.dp,
                ),
            ) {
                item(key = "header") {
                    // One item with the card, so the history stays at HISTORY_ITEM.
                    Column {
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
                        NextSteps.forDelivery(delivery, carrierName, hasLink = trackingLink != null)?.let { step ->
                            NextStepCard(step, onAction = openTrackingPage)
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
                    val expandable = events.size > HISTORY_PREVIEW + 1
                    val collapsed = !showAllHistory && expandable
                    val shown = if (collapsed) events.take(HISTORY_PREVIEW) else events
                    val cards = shown.size + if (expandable) 1 else 0
                    itemsIndexed(shown, key = { i, _ -> "event-$i" }) { i, event ->
                        // One card for the whole history, so the line runs unbroken from stop to stop.
                        GroupCard(index = i, count = cards, joined = true, modifier = Modifier.animateItem(fade, move, fade)) {
                            TimelineRow(
                                event, scanZones[event], isFirst = i == 0, isLast = i == shown.lastIndex, accent = NextSteps.shownStatus(delivery).color,
                                // Only under the newest: an older update's options have gone.
                                link = if (i == 0) NextSteps.linkUnder(event.text, carrierName, hasLink = trackingLink != null) else null,
                                onLink = openTrackingPage,
                            )
                        }
                    }
                    if (expandable) {
                        item(key = "history-toggle") {
                            GroupCard(index = cards - 1, count = cards, joined = true, modifier = Modifier.animateItem(fade, move, fade)) {
                                TextButton(
                                    shapes = ButtonDefaults.shapes(),
                                    onClick = {
                                        showAllHistory = collapsed
                                        // Folding a long list from far down would leave the map on screen
                                        // and the history above it: go back to the start of the history.
                                        if (!collapsed) scope.launch {
                                            if (listState.firstVisibleItemIndex > HISTORY_ITEM) listState.scrollToItem(HISTORY_ITEM)
                                        }
                                    },
                                    modifier = Modifier.padding(start = 36.dp, bottom = 4.dp),
                                ) { Text(if (collapsed) "Show all ${events.size} updates" else "Show fewer updates") }
                            }
                        }
                    }
                }

                when {
                    // Still looking the places up: show nothing yet rather than a note that flips to a map.
                    stops == null -> Unit
                    stops.isNotEmpty() -> {
                        item(key = "map-heading") { Box(Modifier.animateItem(fade, move, fade)) { HiddenHeading("Route map") } }
                        item(key = "map") { Column(Modifier.animateItem(fade, move, fade)) { DeliveryMapCard(delivery, stops) } }
                    }
                    // No updates at all already has its own message above.
                    events.isNotEmpty() -> item(key = "map-none") {
                        Column(Modifier.animateItem(fade, move, fade)) {
                            HiddenHeading("Route map")
                            NoMapNote(hasPlaces = events.any { MapRoute.placeOf(it) != null })
                        }
                    }
                }
            }
        }
    }
}

/**
 * Name, expected date (until delivered), then tracking number and carrier, as plain text under the
 * top bar. The status and the latest update's time aren't repeated here: the history shows them.
 */
@Composable
private fun Header(d: Delivery, carrier: String, onCopy: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        // The screen's title in all but name (the bar shows it only once this scrolls away).
        Text(d.description, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        val sub = Dates.expectedText(d).takeIf { d.status != DeliveryStatus.DELIVERED }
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
                IconButton(shapes = IconButtonDefaults.shapes(), onClick = onCopy) {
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

/**
 * What the user can do when the carrier couldn't deliver or something is wrong ([NextSteps]): a
 * card in the error container colours, above the history, with a filled button to the carrier's
 * page when Courier has one. Its title is a heading, so TalkBack users can jump to it.
 */
@Composable
private fun NextStepCard(step: NextStep, onAction: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = scheme.errorContainer,
        contentColor = scheme.onErrorContainer,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Rounded.Error, contentDescription = null)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(step.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                Text(step.body, style = MaterialTheme.typography.bodyMedium)
                step.action?.let { action ->
                    Button(
                        onClick = onAction,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text(action)
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        // Says the button leaves the app, as the top bar's icon does.
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    }
                }
            }
        }
    }
}

/**
 * One update: date and time, then the place (if known), then what happened, on the timeline line.
 * [zone] is the scan's time zone, if known, for labelling the time when it isn't the phone's.
 * [link] is a button under it, to the carrier's page ([NextSteps.linkUnder]).
 */
@Composable
private fun TimelineRow(event: DeliveryEvent, zone: ZoneId?, isFirst: Boolean, isLast: Boolean, accent: Color, link: String? = null, onLink: () -> Unit = {}) {
    val line = MaterialTheme.colorScheme.outlineVariant
    val dot = MaterialTheme.colorScheme.outline
    Row(
        Modifier
            // One TalkBack stop per update (date, place, what happened), not three or four.
            .semantics(mergeDescendants = true) {}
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
            Dates.eventDate(event.date, zone)?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.readAs(it, Dates.eventDateSpoken(event.date, zone)),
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
            if (link != null) {
                // Lined up with the text above: the button's own padding hangs into the margin.
                TextButton(onClick = onLink, shapes = ButtonDefaults.shapes(), modifier = Modifier.offset(x = (-16).dp)) {
                    Text(link, Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                }
            }
        }
    }
}
