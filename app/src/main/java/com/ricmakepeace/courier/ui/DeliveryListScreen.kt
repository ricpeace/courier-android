package com.ricmakepeace.courier.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ricmakepeace.courier.UiState
import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeliveryListScreen(
    state: UiState,
    onOpen: (Delivery) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    val (active, delivered) = remember(state.visibleDeliveries) {
        val (done, open) = state.visibleDeliveries.partition { it.status == DeliveryStatus.DELIVERED }
        // Soonest first; deliveries without a date keep Parcel's order at the end.
        open.sortedBy { Dates.daysUntil(it) ?: Long.MAX_VALUE } to done
    }
    // As on the detail screen, the title is a heading at the top of the list, level with a parcel's
    // name there; the bar shows it only once that heading has scrolled away.
    val listState = rememberLazyListState()
    val headingGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { if (headingGone) Text("Deliveries", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings") }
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
                when {
                    !state.hasKey -> item(key = "connect") { ConnectCard(onSettings) }
                    !state.cacheLoaded -> Unit
                    state.visibleDeliveries.isEmpty() -> item(key = "empty") { EmptyState(state.lastUpdated == 0L) }
                    else -> {
                        deliverySection("Active", active, state.shortTexts, onOpen)
                        deliverySection("Delivered", delivered, state.shortTexts, onOpen)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.deliverySection(
    title: String,
    items: List<Delivery>,
    shortTexts: Map<String, String>,
    onOpen: (Delivery) -> Unit,
) {
    if (items.isEmpty()) return
    // No visible heading: the status icons already tell active and delivered apart. The gap is a
    // heading for TalkBack only, a little smaller under the "Updated" line.
    item(key = "section-$title") { HiddenHeading(title, height = if (title == "Active") 12.dp else 24.dp) }
    // Keyed by delivery, not position, so rows keep their identity when the order changes.
    // A repeated id (not expected from Parcel) gets a suffix instead of crashing the list.
    val seen = HashMap<String, Int>()
    val keys = items.map { d ->
        val n = (seen[d.id] ?: 0) + 1
        seen[d.id] = n
        if (n == 1) "$title-${d.id}" else "$title-${d.id}#$n"
    }
    itemsIndexed(items, key = { i, _ -> keys[i] }) { i, d ->
        GroupCard(index = i, count = items.size) {
            DeliveryRow(d, shortTexts, onClick = { onOpen(d) })
        }
    }
}

/**
 * As in Parcel: name, then the latest update, then when it's due (or arrived), if known. A name or
 * update that won't fit shows its AI-shortened version, if there is one ([shortTexts]).
 */
@Composable
private fun DeliveryRow(d: Delivery, shortTexts: Map<String, String>, onClick: () -> Unit) {
    val days = Dates.daysUntil(d)?.takeIf { it >= 0 }
    ListItem(
        headlineContent = { FittingText(d.description, shortTexts[d.description]) },
        supportingContent = {
            Column {
                val update = d.latestEvent?.text?.takeIf { it.isNotBlank() } ?: d.status.label
                FittingText(update, shortTexts[update], maxLines = 2)
                deliveryWhen(d)?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        },
        leadingContent = { StatusIcon(d.status) },
        trailingContent = days?.let { { DaysBadge(it, d.status) } },
        colors = cardListItemColors(),
        // On the list item itself, so its text and the click are a single accessibility node.
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** The big "days to go" number at the end of each active delivery. */
@Composable
private fun DaysBadge(days: Long, status: DeliveryStatus) {
    Column(Modifier.widthIn(min = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (days == 0L) {
            Text("Today", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = status.color)
        } else {
            Text("$days", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = status.color)
            Text(
                if (days == 1L) "day" else "days",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ConnectCard(onSettings: () -> Unit) {
    val uri = LocalUriHandler.current
    TonalCard(Modifier.padding(top = 16.dp)) {
        Text("Connect your Parcel account", style = MaterialTheme.typography.titleLarge)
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
        Button(onClick = onSettings, modifier = Modifier.fillMaxWidth()) { Text("Add API key") }
        TextButton(onClick = { uri.openUri(PARCEL_URL) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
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
