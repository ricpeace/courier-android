package com.ricmakepeace.courier.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.icon

/** Parcel's home page, where people can get the app and its Premium subscription Courier needs. */
internal const val PARCEL_URL = "https://parcelapp.net"

@Composable
fun StatusIcon(status: DeliveryStatus, size: Dp = 40.dp) {
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(status.color),
        contentAlignment = Alignment.Center,
    ) {
        Icon(status.icon, contentDescription = status.label, tint = Color.White, modifier = Modifier.size(size * 0.55f))
    }
}

/** Supporting text under a group, e.g. what a setting does. */
@Composable
fun SectionFooter(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp),
    )
}

/** Standard Material back arrow for a top app bar. */
@Composable
fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
    }
}

/** Close (X) for full-screen dialogs such as Add Delivery. */
@Composable
fun CloseButton(onClick: () -> Unit, label: String = "Close") {
    IconButton(onClick = onClick) {
        Icon(Icons.Rounded.Close, contentDescription = label)
    }
}

/** A list section's title: Material subheader, sentence case, in the primary colour. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp),
    )
}

/** Large corners at the ends of a group, small ones where its items meet (Material 3 Expressive lists). */
@Composable
fun groupShape(index: Int, count: Int, joined: Boolean = false): Shape {
    val outer = MaterialTheme.shapes.large.topStart
    val inner = if (joined) CornerSize(0.dp) else MaterialTheme.shapes.extraSmall.topStart
    return RoundedCornerShape(
        topStart = if (index == 0) outer else inner,
        topEnd = if (index == 0) outer else inner,
        bottomStart = if (index == count - 1) outer else inner,
        bottomEnd = if (index == count - 1) outer else inner,
    )
}

/**
 * One item of a group of tonal cards: each item its own surface, 2 dp apart, with the group's
 * outer corners rounded. Clickable items get a ripple clipped to their shape. [joined] items
 * touch, so the group reads as one card (e.g. a timeline whose line runs through every item).
 */
@Composable
fun GroupCard(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    joined: Boolean = false,
    content: @Composable () -> Unit,
) {
    val shape = groupShape(index, count, joined)
    val color = MaterialTheme.colorScheme.surfaceContainer
    val outer = modifier
        .padding(horizontal = 16.dp)
        .padding(bottom = if (index < count - 1 && !joined) 2.dp else 0.dp)
        .fillMaxWidth()
    if (onClick != null) {
        Surface(onClick = onClick, enabled = enabled, shape = shape, color = color, modifier = outer, content = content)
    } else {
        Surface(shape = shape, color = color, modifier = outer, content = content)
    }
}

/** A single tonal card holding free-form content, padded like the list items around it. */
@Composable
fun TonalCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GroupCard(index = 0, count = 1, modifier = modifier) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

/** List item colours for rows that sit on a [GroupCard], which supplies the background. */
@Composable
internal fun cardListItemColors() = ListItemDefaults.colors(containerColor = Color.Transparent)

/** A Material list item on a tonal card: headline, optional supporting text, leading and trailing slots. */
@Composable
fun ListRow(
    headline: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    headlineColor: Color = Color.Unspecified,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(headline, color = headlineColor) },
        supportingContent = supporting?.let { { Text(it) } },
        leadingContent = leading,
        trailingContent = trailing,
        colors = cardListItemColors(),
        modifier = modifier,
    )
}

/** A list item with a switch. Only the switch toggles; [onClick] (if given) makes the row itself tappable. */
@Composable
fun SwitchListRow(
    headline: String,
    supporting: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    ListRow(
        headline = headline,
        supporting = supporting,
        trailing = { Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled) },
        modifier = modifier,
    )
}

/** A label with its value at the end, e.g. "Refreshes this hour   3 of 20". */
@Composable
fun ValueListRow(label: String, value: String, modifier: Modifier = Modifier) {
    ListRow(
        headline = label,
        trailing = {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        modifier = modifier,
    )
}
