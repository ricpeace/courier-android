package com.ricmakepeace.courier.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.icon

/**
 * Widest a form (Add, Settings) gets beside the list: past this, lines get hard to follow and fields
 * look stretched. Wider panes centre it. Material suggests 600 to 840 dp for single-column content.
 * Phones never apply it, so they look as they always did, even on their side.
 */
internal val FormMaxWidth = 640.dp

/** Widest a delivery's history gets beside the list before it's centred. */
internal val ReadingMaxWidth = 840.dp

/**
 * Centres a scrolling column at most [max] wide. Put it after `verticalScroll` so the whole width,
 * margins included, still scrolls. Narrower than [max], it just fills the width.
 */
internal fun Modifier.centredMaxWidth(max: Dp): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max).fillMaxWidth()

/**
 * Padding for each side of a lazy list so its items are at most [max] wide and centred in
 * [available]. As content padding, not a modifier, so the margins still scroll the list.
 */
internal fun sideInset(available: Dp, max: Dp): Dp = ((available - max) / 2).coerceAtLeast(0.dp)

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

/**
 * [text], or [short] in its place when [text] wouldn't fit in [maxLines] (and [short] is known).
 * Both are laid out; only the one shown is placed. TalkBack always reads the full [text].
 */
@Composable
internal fun FittingText(
    text: String,
    short: String?,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
) {
    if (short == null || short == text) {
        Text(text, modifier, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        return
    }
    val measurer = rememberTextMeasurer()
    Layout(
        content = {
            Text(text, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
            Text(short, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        },
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
    ) { measurables, constraints ->
        val fits = !measurer.measure(
            text, style, maxLines = maxLines,
            constraints = Constraints(maxWidth = constraints.maxWidth),
        ).hasVisualOverflow
        val shown = measurables[if (fits) 0 else 1].measure(constraints)
        layout(shown.width, shown.height) { shown.place(0, 0) }
    }
}

/** When it's due ("Expected tomorrow") or, once delivered, when it arrived. Null when Parcel doesn't know. */
internal fun deliveryWhen(d: Delivery): String? =
    if (d.status == DeliveryStatus.DELIVERED) {
        d.latestEvent?.date?.takeIf { it.isNotBlank() }?.let { "Delivered ${Dates.eventDate(it)}" }
    } else {
        Dates.expectedText(d)
    }

/**
 * Space between sections that is also a heading for TalkBack only: the sections are obvious by
 * sight, but screen-reader users can still jump between them.
 */
@Composable
fun HiddenHeading(text: String, height: Dp = 24.dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .semantics {
                heading()
                contentDescription = text
            },
    )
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
        // It looks like a heading, so TalkBack users can jump between sections by heading too.
        modifier = modifier.padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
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
 * outer corners rounded. [joined] items touch, so the group reads as one card (e.g. a timeline
 * whose line runs through every item).
 *
 * The card itself is never clickable: a tappable row passes `onClick` to the [ListRow] inside, so
 * the label and the action are one node for TalkBack. The card clips the ripple to its shape.
 */
@Composable
fun GroupCard(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    joined: Boolean = false,
    /** A selected row (the delivery open beside the list) uses secondaryContainer, as Material marks selection. */
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = groupShape(index, count, joined),
        color = color,
        modifier = modifier
            .padding(horizontal = 16.dp)
            .padding(bottom = if (index < count - 1 && !joined) 2.dp else 0.dp)
            .fillMaxWidth(),
        content = content,
    )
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

/**
 * A Material list item on a tonal card: headline, optional supporting text, leading and trailing
 * slots. [onClick] makes the whole row tappable.
 */
@Composable
fun ListRow(
    headline: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    headlineColor: Color = Color.Unspecified,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    ListItem(
        headlineContent = { Text(headline, color = headlineColor) },
        supportingContent = supporting?.let { { Text(it) } },
        leadingContent = leading,
        trailingContent = trailing,
        colors = cardListItemColors(),
        // On the list item itself, so its text and the click are a single accessibility node.
        // Role.Button so TalkBack says what a double tap does, not just "double tap to activate".
        modifier = if (onClick != null) modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else modifier,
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
    onClick: (() -> Unit)? = null,
) {
    ListRow(
        headline = headline,
        supporting = supporting,
        trailing = {
            // The switch is its own TalkBack stop (only it toggles), so it needs the row's name, or it's just "On, switch".
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = headline },
            )
        },
        onClick = onClick,
        modifier = modifier,
    )
}

/** A label with its value at the end, e.g. "Refreshes this hour   3 of 20". */
@Composable
fun ValueListRow(label: String, value: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    ListRow(
        headline = label,
        trailing = {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        onClick = onClick,
        modifier = modifier,
    )
}
