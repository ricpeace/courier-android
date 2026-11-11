package com.ricmakepeace.courier.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** One row of an iOS-style inset grouped list: rounded at the ends of its group, hairline between rows. */
@Composable
fun GroupedItem(
    index: Int,
    count: Int,
    dividerInset: Dp = 16.dp,
    showDivider: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val r = 14.dp
    val top = if (index == 0) r else 0.dp
    val bottom = if (index == count - 1) r else 0.dp
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        content()
        if (showDivider && index < count - 1) {
            HorizontalDivider(
                modifier = Modifier.padding(start = dividerInset),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@Composable
fun InsetCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    GroupedItem(index = 0, count = 1) { Column(modifier, content = content) }

@Composable
fun SectionHeader(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, letterSpacing = 0.3.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
fun SectionFooter(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp),
    )
}

/** iOS-style navigation bar: text back button on the left, title in the middle, optional action. */
@Composable
fun NavBar(
    title: String,
    backLabel: String? = null,
    onBack: (() -> Unit)? = null,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    actionBusy: Boolean = false,
    onAction: (() -> Unit)? = null,
) {
    // Three slots: back, title, action. The title is centred and gets whatever width is left once
    // the wider of the two sides is reserved on both, so it never runs into them at any font size.
    Layout(
        content = {
            Box {
                if (onBack != null) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onBack)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (backLabel == null || backLabel == "Cancel") {
                            Text(backLabel ?: "Back", color = MaterialTheme.colorScheme.primary, fontSize = 17.sp)
                        } else {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBackIos, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp),
                            )
                            Text(backLabel, color = MaterialTheme.colorScheme.primary, fontSize = 17.sp)
                        }
                    }
                }
            }
            Text(
                title,
                modifier = Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Box(Modifier.padding(end = 8.dp)) {
                if (onAction != null && actionLabel != null) {
                    if (actionBusy) {
                        CircularProgressIndicator(Modifier.padding(8.dp).size(22.dp), strokeWidth = 2.dp)
                    } else {
                        Text(
                            actionLabel,
                            color = if (actionEnabled) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = actionEnabled, onClick = onAction)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .height(52.dp),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val back = measurables[0].measure(loose)
        val action = measurables[2].measure(loose)
        val side = maxOf(back.width, action.width)
        val title = measurables[1].measure(loose.copy(maxWidth = (constraints.maxWidth - 2 * side).coerceAtLeast(0)))
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        layout(width, height) {
            back.place(0, (height - back.height) / 2)
            title.place((width - title.width) / 2, (height - title.height) / 2)
            action.place(width - action.width, (height - action.height) / 2)
        }
    }
}

@Composable
fun KeyValueRow(label: String, value: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

// ---- Material 3 building blocks ----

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
    supporting: String? = null,
    headlineColor: Color = Color.Unspecified,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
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
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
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
