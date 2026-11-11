package com.ricmakepeace.courier.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ricmakepeace.courier.UiState
import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeliveryListScreen(
    state: UiState,
    carrierNames: Map<String, String>,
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

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            item(key = "header") {
                LargeHeader(
                    subtitle = if (state.hasKey) Dates.updatedAgo(state.lastUpdated) else null,
                    showAdd = state.hasKey,
                    onAdd = onAdd,
                    onSettings = onSettings,
                )
            }
            when {
                !state.hasKey -> item(key = "connect") { ConnectCard(onSettings) }
                !state.cacheLoaded -> Unit
                state.visibleDeliveries.isEmpty() -> item(key = "empty") { EmptyState(state.lastUpdated == 0L) }
                else -> {
                    deliverySection("Active", active, carrierNames, onOpen)
                    deliverySection("Delivered", delivered, carrierNames, onOpen)
                }
            }
        }
    }
}

@Composable
private fun LargeHeader(subtitle: String?, showAdd: Boolean, onAdd: () -> Unit, onSettings: () -> Unit) {
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            IconButton(onClick = onSettings) {
                Icon(Icons.Rounded.Settings, "Settings", tint = MaterialTheme.colorScheme.primary)
            }
            if (showAdd) {
                IconButton(onClick = onAdd) {
                    Icon(Icons.Rounded.Add, "Add delivery", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                }
            }
        }
        Text(
            "Deliveries",
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        }
    }
}

private fun LazyListScope.deliverySection(
    title: String,
    items: List<Delivery>,
    carrierNames: Map<String, String>,
    onOpen: (Delivery) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "section-$title") { SectionHeader(title) }
    // Keyed by delivery, not position, so rows keep their identity when the order changes.
    // A repeated id (not expected from Parcel) gets a suffix instead of crashing the list.
    val seen = HashMap<String, Int>()
    val keys = items.map { d ->
        val n = (seen[d.id] ?: 0) + 1
        seen[d.id] = n
        if (n == 1) "$title-${d.id}" else "$title-${d.id}#$n"
    }
    itemsIndexed(items, key = { i, _ -> keys[i] }) { i, d ->
        GroupedItem(index = i, count = items.size, dividerInset = 68.dp) {
            DeliveryRow(d, carrierNames[d.carrierCode], onClick = { onOpen(d) })
        }
    }
}

@Composable
private fun DeliveryRow(d: Delivery, carrierName: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusIcon(d.status)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                d.description,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                d.latestEvent?.text?.takeIf { it.isNotBlank() } ?: d.status.label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(carrierName, d.latestEvent?.date?.takeIf { it.isNotBlank() }?.let(Dates::eventDate))
            if (meta.isNotEmpty()) {
                Text(
                    meta.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        DaysBadge(d)
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
        )
    }
}

/** The big "days to go" number on the right of each active delivery. */
@Composable
private fun DaysBadge(d: Delivery) {
    val days = Dates.daysUntil(d) ?: return
    if (days < 0) return
    Column(
        Modifier.padding(start = 8.dp).width(52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (days == 0L) {
            Text("Today", color = d.status.color, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        } else {
            Text("$days", color = d.status.color, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 28.sp)
            Text(
                if (days == 1L) "day" else "days",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun ConnectCard(onSettings: () -> Unit) {
    val uri = LocalUriHandler.current
    Column(Modifier.padding(top = 24.dp)) {
        InsetCard(Modifier.padding(20.dp)) {
            Text("Connect your Parcel account", style = MaterialTheme.typography.titleMedium)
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
            Button(onClick = onSettings, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Text("Add API key")
            }
            TextButton(onClick = { uri.openUri(PARCEL_URL) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text("Get Parcel Premium")
            }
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
            tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(56.dp),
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
