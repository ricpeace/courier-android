package com.ricmakepeace.courier.ui

import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ricmakepeace.courier.UiState
import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.GitHubReleases
import com.ricmakepeace.courier.data.NextSteps
import com.ricmakepeace.courier.data.WhenText
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeliveryListScreen(
    state: UiState,
    onOpen: (Delivery) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    /** "Not now" on the card about a newer Courier. */
    onDismissUpdate: () -> Unit,
    /** The delivery open beside the list (two panes only), marked as selected. */
    selectedId: String? = null,
    /** Where the list opens (first visible item, offset): the list moves when a foldable folds or unfolds. */
    initialScroll: Pair<Int, Int> = 0 to 0,
    /** Reports scrolling, so the next list (after a fold or unfold) opens at the same place. */
    onScrolled: (index: Int, offset: Int) -> Unit = { _, _ -> },
) {
    // The dates are worked out once per delivery, not on every comparison or row redraw; today's
    // date is a key so they move on at midnight, as the rows' own text did.
    val today = LocalDate.now()
    val (active, delivered) = remember(state.visibleDeliveries, today) {
        val (done, open) = state.visibleDeliveries.map { ListEntry(it, today) }.partition { it.delivery.status == DeliveryStatus.DELIVERED }
        // Missed, today's, overdue, then soonest first; deliveries without a date keep Parcel's order at the end.
        open.sortedBy { it.order } to done
    }
    // As on the detail screen, the title is a heading at the top of the list, level with a parcel's
    // name there; the bar shows it only once that heading has scrolled away.
    val listState = rememberLazyListState(initialScroll.first, initialScroll.second)
    val reportScroll by rememberUpdatedState(onScrolled)
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> reportScroll(index, offset) }
    }
    val headingGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { if (headingGone) Text("Deliveries", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    // Pull to refresh is a drag; this does the same for a keyboard, a switch or a
                    // finger that can't drag (WCAG 2.1.1, 2.5.7). Off while a refresh runs, as a pull
                    // can't start a second one either; the pull indicator shows it's busy.
                    if (state.hasKey) {
                        IconButton(shapes = IconButtonDefaults.shapes(), onClick = onRefresh, enabled = !state.refreshing) { Icon(Icons.Rounded.Refresh, "Refresh") }
                    }
                    IconButton(shapes = IconButtonDefaults.shapes(), onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings") }
                },
                scrollBehavior = scroll,
            )
        },
        floatingActionButton = {
            if (state.hasKey) {
                FloatingActionButton(onClick = onAdd) { Icon(Icons.Rounded.Add, "Add delivery") }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
        ) {
            LazyColumn(
                state = listState,
                // The bar's scroll connection (it tints the bar once the list scrolls under it) goes
                // here, inside the pull-to-refresh box, so the two don't compete for the same drag.
                modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
                // Room at the end so the FAB never covers the last delivery.
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 88.dp),
            ) {
                item(key = "title") {
                    Text(
                        "Deliveries",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() },
                    )
                }
                if (state.hasKey) {
                    // In the list, not the bar: the bar's heights are fixed and would clip a second line at large text sizes.
                    item(key = "updated") {
                        Text(
                            Dates.updatedAgo(state.lastUpdated),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
                state.updateToAnnounce?.let { version ->
                    item(key = "update") { UpdateCard(version, onDismissUpdate) }
                }
                when {
                    !state.hasKey -> item(key = "connect") { ConnectCard(onSettings) }
                    !state.cacheLoaded -> Unit
                    state.visibleDeliveries.isEmpty() -> item(key = "empty") { EmptyState(state.lastUpdated == 0L) }
                    else -> {
                        deliverySection("Active", active, state.shortTexts, selectedId, onOpen)
                        deliverySection("Delivered", delivered, state.shortTexts, selectedId, onOpen)
                    }
                }
            }
        }
    }
}

/** A delivery with the dates its row shows, worked out once. */
private class ListEntry(val delivery: Delivery, today: LocalDate) {
    val daysUntil: Long? = Dates.daysUntil(delivery, today)
    val order: Long = Dates.dueOrder(delivery, today)
    val whenText: WhenText? = deliveryWhen(delivery)
}

private fun LazyListScope.deliverySection(
    title: String,
    items: List<ListEntry>,
    shortTexts: Map<String, String>,
    selectedId: String?,
    onOpen: (Delivery) -> Unit,
) {
    if (items.isEmpty()) return
    // No visible heading: the status icons already tell active and delivered apart. The gap is a
    // heading for TalkBack only, a little smaller under the "Updated" line.
    item(key = "section-$title") { HiddenHeading(title, height = if (title == "Active") 12.dp else 24.dp) }
    // Keyed by delivery, not position, so rows keep their identity when the order changes.
    // A repeated id (not expected from Parcel) gets a suffix instead of crashing the list.
    val seen = HashMap<String, Int>()
    val keys = items.map { entry ->
        val d = entry.delivery
        val n = (seen[d.id] ?: 0) + 1
        seen[d.id] = n
        if (n == 1) "$title-${d.id}" else "$title-${d.id}#$n"
    }
    itemsIndexed(items, key = { i, _ -> keys[i] }) { i, entry ->
        val selected = entry.delivery.id == selectedId
        DeliveryRow(entry, shortTexts, selected, i, items.size, onClick = { onOpen(entry.delivery) })
    }
}

/**
 * As in Parcel: name, then the latest update, then when it's due (or arrived), if known. A name or
 * update that won't fit shows its AI-shortened version, if there is one ([shortTexts]).
 */
@Composable
private fun DeliveryRow(
    entry: ListEntry,
    shortTexts: Map<String, String>,
    selected: Boolean,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    val d = entry.delivery
    val status = NextSteps.shownStatus(d)
    val days = entry.daysUntil?.takeIf { it >= 0 }
    val onCard = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    val interaction = remember { MutableInteractionSource() }
    val segment = segmentShapes(index, count)
    // The delivery open beside the list (two panes) gets Material's selected look: tinted, fully rounded.
    val shapes = if (selected) segment.copy(shape = segment.selectedShape, focusedShape = segment.selectedShape) else segment
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        supportingContent = {
            Column {
                val update = d.latestEvent?.text?.takeIf { it.isNotBlank() } ?: status.label
                FittingText(update, shortTexts[update], maxLines = 2)
                entry.whenText?.let {
                    Text(
                        it.short,
                        color = onCard,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp).readAs(it.short, it.spoken),
                    )
                }
            }
        },
        leadingContent = { StatusIcon(status) },
        trailingContent = days?.let { { DaysBadge(it, status, selected) } },
        colors = segmentColors(selected),
        interactionSource = interaction,
        // Role.Button so TalkBack says what a double tap does.
        modifier = Modifier
            .segment(index, count)
            .focusOutline(interaction, MaterialTheme.colorScheme.primary, shapes.shape)
            .semantics { role = Role.Button }
            // Only when true: "not selected" on every row of a phone's list would just be noise.
            .then(if (selected) Modifier.semantics { this.selected = true } else Modifier),
    ) {
        FittingText(d.description, shortTexts[d.description])
    }
}

/** The big "days to go" number at the end of each active delivery. */
@Composable
private fun DaysBadge(days: Long, status: DeliveryStatus, selected: Boolean) {
    // The status's text tone, not its accent, which fails contrast on the card. The selected row's
    // tint is too mid-toned for any status colour, so there it takes the row's own text colour.
    val color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else status.textColor
    Column(Modifier.widthIn(min = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (days == 0L) {
            Text("Today", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = color)
        } else {
            Text("$days", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = color)
            Text(
                if (days == 1L) "day" else "days",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A newer Courier is on GitHub, which doesn't update installed apps itself. */
@Composable
private fun UpdateCard(version: String, onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    TonalCard(Modifier.padding(top = 16.dp)) {
        Text("Courier $version is available", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(
            "Download it from GitHub and install it over this one. Your settings stay.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        // Wraps at large text sizes.
        FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text("Not now") }
            Button(shapes = ButtonDefaults.shapes(), onClick = { uri.openUri(GitHubReleases.PAGE) }) { Text("Get update") }
        }
    }
}

@Composable
private fun ConnectCard(onSettings: () -> Unit) {
    val uri = LocalUriHandler.current
    TonalCard(Modifier.padding(top = 16.dp)) {
        Text("Connect your Parcel account", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(
            "This app shows the same deliveries as Parcel on your Mac and iPhone. " +
                "It needs a Parcel Premium subscription, so if you don't have one yet, " +
                "please subscribe in Parcel first. It's what makes Courier possible.\n\n" +
                "Then get your Parcel API key:\n\n" +
                "1. Open web.parcelapp.net and sign in\n" +
                "2. Click \"API\", then \"Create a Key\"\n" +
                "3. Copy the key and paste it in Settings",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
        )
        Button(shapes = ButtonDefaults.shapes(), onClick = onSettings, modifier = Modifier.fillMaxWidth()) { Text("Add API key") }
        TextButton(shapes = ButtonDefaults.shapes(), onClick = { uri.openUri(PARCEL_URL) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("Get Parcel Premium")
        }
    }
}

@Composable
private fun EmptyState(neverLoaded: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(top = 96.dp, start = 40.dp, end = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Rounded.Inventory2, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(56.dp),
        )
        Text(
            if (neverLoaded) "Pull down to load your deliveries" else "No deliveries",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            "Deliveries you add here, on your Mac or iPhone appear in this list.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
