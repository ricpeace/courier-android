package com.ricmakepeace.courier.ui

import androidx.compose.material3.IconButtonDefaults
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.SegmentedListItem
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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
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
import com.ricmakepeace.courier.data.ScanZones
import com.ricmakepeace.courier.data.WhenText
import com.ricmakepeace.courier.data.icon
import com.ricmakepeace.courier.data.spokenText

/**
 * True when screens open beside the list (a tablet or an unfolded foldable), set once by
 * [CourierApp]. Screens use it only to cap their width (see [FormMaxWidth], [ReadingMaxWidth]).
 */
internal val LocalTwoPane = compositionLocalOf { false }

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
        modifier = Modifier.size(size).clip(CircleShape).background(status.circleColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(status.icon, contentDescription = status.label, tint = status.textColor, modifier = Modifier.size(size * 0.55f))
    }
}

/**
 * [text], or [short] in its place when [text] wouldn't fit in [maxLines] (and [short] is known).
 * Both are laid out; only the one shown is placed. TalkBack reads the full [text], led by the short
 * one while that's what is on screen ([spokenText]), so Voice Access users can say what they see.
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
    // Which one is on screen is only known once measured; the spoken text follows a frame later.
    var shortShown by remember { mutableStateOf(false) }
    Layout(
        content = {
            Text(text, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
            Text(short, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        },
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(if (shortShown) spokenText(short, text) else text) },
    ) { measurables, constraints ->
        val fits = !measurer.measure(
            text, style, maxLines = maxLines,
            constraints = Constraints(maxWidth = constraints.maxWidth),
        ).hasVisualOverflow
        if (shortShown == fits) shortShown = !fits
        val shown = measurables[if (fits) 0 else 1].measure(constraints)
        layout(shown.width, shown.height) { shown.place(0, 0) }
    }
}

/**
 * When it's due ("Expected tomorrow") or, once delivered, when it arrived (the time labelled with the
 * scan's zone where it isn't the phone's, see [ScanZones]). Null when Parcel doesn't know.
 */
internal fun deliveryWhen(d: Delivery): WhenText? =
    if (d.status == DeliveryStatus.DELIVERED) {
        d.latestEvent?.let { e ->
            val zone = ScanZones.of(d)[e]
            Dates.eventDate(e.date, zone)?.let { WhenText("Delivered $it", "Delivered ${Dates.eventDateSpoken(e.date, zone)}") }
        }
    } else {
        Dates.expectedText(d)?.let { WhenText(it, it) }
    }

/** Has TalkBack read [spoken] in place of the [shown] text when they differ ("British Summer Time" for "BST"). */
internal fun Modifier.readAs(shown: String, spoken: String?): Modifier =
    if (spoken == null || spoken == shown) this else semantics { contentDescription = spoken }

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
    IconButton(shapes = IconButtonDefaults.shapes(), onClick = onClick) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
    }
}

/** Close (X) for full-screen dialogs such as Add Delivery. */
@Composable
fun CloseButton(onClick: () -> Unit, label: String = "Close") {
    IconButton(shapes = IconButtonDefaults.shapes(), onClick = onClick) {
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

/**
 * The shape of the [GroupCard] a row sits on, so a row's focus outline follows the card's corners
 * (the card clips anything outside them).
 */
internal val LocalCardShape = staticCompositionLocalOf<Shape> { RectangleShape }

/**
 * Draws a 2 dp outline in [color] (use `primary`: at least 3:1 on Courier's cards) just inside the
 * bounds, in [shape], while [interactionSource] has focus. Material's own focus tint on a tonal card
 * is faint (WCAG 2.4.7). Compose clickables only take focus from a keyboard or D-pad, never from a
 * touch, so touch users never see it. Pass the same [interactionSource] to the `clickable`.
 */
internal fun Modifier.focusOutline(interactionSource: InteractionSource, color: Color, shape: Shape): Modifier =
    this then FocusOutlineElement(interactionSource, color, shape)

private data class FocusOutlineElement(
    val interactionSource: InteractionSource,
    val color: Color,
    val shape: Shape,
) : ModifierNodeElement<FocusOutlineNode>() {
    override fun create() = FocusOutlineNode(interactionSource, color, shape)
    override fun update(node: FocusOutlineNode) = node.update(interactionSource, color, shape)

    // So Android Studio's Layout Inspector shows it like Compose's own modifiers.
    override fun InspectorInfo.inspectableProperties() {
        name = "focusOutline"
        properties["color"] = color
        properties["shape"] = shape
    }
}

private class FocusOutlineNode(
    private var interactionSource: InteractionSource,
    private var color: Color,
    private var shape: Shape,
) : Modifier.Node(), DrawModifierNode {
    private var focused = false
    private var watching: Job? = null

    override fun onAttach() = watch()

    fun update(source: InteractionSource, color: Color, shape: Shape) {
        this.color = color
        this.shape = shape
        if (source != interactionSource) {
            interactionSource = source
            if (isAttached) watch()
        }
        if (isAttached) invalidateDraw()
    }

    private fun watch() {
        watching?.cancel()
        focused = false
        watching = coroutineScope.launch {
            val foci = mutableListOf<FocusInteraction.Focus>()
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> foci += interaction
                    is FocusInteraction.Unfocus -> foci -= interaction.focus
                }
                if (foci.isNotEmpty() != focused) {
                    focused = foci.isNotEmpty()
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!focused) return
        val width = 2.dp.toPx()
        // Inset by half the stroke, so all of it is inside the clip of the card it sits on.
        val outline = shape.createOutline(Size(size.width - width, size.height - width), layoutDirection, this)
        translate(width / 2, width / 2) { drawOutline(outline, color, style = Stroke(width)) }
    }
}

/** Large corners at the ends of a group, small ones where its items meet, as [ListItemDefaults.segmentedShapes]. */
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
 * One item of a group of tonal cards holding free-form content (a timeline, the map, a form):
 * each item its own surface, 2 dp apart, with the group's outer corners rounded, matching the
 * segmented rows of [ListRow]. [joined] items touch, so the group reads as one card (e.g. a
 * timeline whose line runs through every item). Rows of text use [ListRow] instead.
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
    val shape = groupShape(index, count, joined)
    Surface(
        shape = shape,
        color = color,
        modifier = modifier
            .padding(horizontal = 16.dp)
            .padding(bottom = if (index < count - 1 && !joined) 2.dp else 0.dp)
            .fillMaxWidth(),
    ) {
        CompositionLocalProvider(LocalCardShape provides shape, content = content)
    }
}

/** A single tonal card holding free-form content, padded like the list items around it. */
@Composable
fun TonalCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GroupCard(index = 0, count = 1, modifier = modifier) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

/**
 * The shapes of row [index] of [count] in a segmented list: large outer corners, small inner ones,
 * and Material's large corners while pressed. Focus keeps the resting shape, so Courier's own focus
 * outline ([focusOutline]) follows the row's edge.
 */
@Composable
internal fun segmentShapes(index: Int, count: Int): ListItemShapes {
    val shapes = ListItemDefaults.segmentedShapes(index, count)
    return shapes.copy(focusedShape = shapes.shape)
}

/** Courier's segments are tonal cards on the page; a selected one uses secondaryContainer, as Material marks selection. */
@Composable
internal fun segmentColors(selected: Boolean = false, contentColor: Color = Color.Unspecified): ListItemColors {
    val scheme = MaterialTheme.colorScheme
    return if (selected) {
        ListItemDefaults.segmentedColors(
            containerColor = scheme.secondaryContainer,
            contentColor = scheme.onSecondaryContainer,
            supportingContentColor = scheme.onSecondaryContainer,
        )
    } else {
        ListItemDefaults.segmentedColors(containerColor = scheme.surfaceContainer, contentColor = contentColor)
    }
}

/** Side margins and the gap under each row but the last, like [GroupCard]. */
internal fun Modifier.segment(index: Int, count: Int): Modifier =
    padding(horizontal = 16.dp)
        .padding(bottom = if (index < count - 1) ListItemDefaults.SegmentedGap else 0.dp)
        .fillMaxWidth()

/**
 * A row of a segmented list (Material 3 Expressive): headline, optional supporting text, leading
 * and trailing slots, on its own tonal segment, row [index] of [count]. [onClick] makes the whole
 * row tappable (its corners round up while pressed); with [selected] it's one choice of a
 * single-choice list (TalkBack hears a radio button).
 */
@Composable
fun ListRow(
    headline: String,
    modifier: Modifier = Modifier,
    index: Int = 0,
    count: Int = 1,
    supporting: String? = null,
    headlineColor: Color = Color.Unspecified,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    selected: Boolean? = null,
    enabled: Boolean = true,
) {
    val shapes = segmentShapes(index, count)
    val colors = segmentColors(contentColor = headlineColor)
    val outer = modifier.segment(index, count)
    if (onClick == null) {
        // A row that can't be tapped has no enabled state of its own: a disabled one (e.g. its
        // switch can't be used) dims its text as Material's disabled content does, onSurface at 38%.
        val dimmed = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        val content: @Composable () -> Unit = { Text(headline, color = dimmed) }
        val supportingContent: (@Composable () -> Unit)? = supporting?.let { { Text(it, color = dimmed) } }
        SegmentedListItem(
            shapes = shapes,
            modifier = outer,
            leadingContent = leading,
            trailingContent = trailing,
            supportingContent = supportingContent,
            colors = colors,
            content = content,
        )
        return
    }
    val content: @Composable () -> Unit = { Text(headline) }
    val supportingContent: (@Composable () -> Unit)? = supporting?.let { { Text(it) } }
    val interaction = remember { MutableInteractionSource() }
    val focusable = outer.focusOutline(interaction, MaterialTheme.colorScheme.primary, shapes.shape)
    if (selected != null) {
        // The radio button shows the choice, so the row keeps its colour and shape when selected.
        SegmentedListItem(
            selected = selected,
            onClick = onClick,
            shapes = shapes.copy(selectedShape = shapes.shape),
            modifier = focusable,
            enabled = enabled,
            leadingContent = leading,
            trailingContent = trailing,
            supportingContent = supportingContent,
            colors = ListItemDefaults.segmentedColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = headlineColor,
                selectedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            interactionSource = interaction,
            content = content,
        )
    } else {
        SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            // Role.Button so TalkBack says what a double tap does, not just "double tap to activate".
            modifier = focusable.semantics { role = Role.Button },
            enabled = enabled,
            leadingContent = leading,
            trailingContent = trailing,
            supportingContent = supportingContent,
            colors = colors,
            interactionSource = interaction,
            content = content,
        )
    }
}

/** A list item with a switch. Only the switch toggles; [onClick] (if given) makes the row itself tappable. */
@Composable
fun SwitchListRow(
    headline: String,
    supporting: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    index: Int = 0,
    count: Int = 1,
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
        index = index,
        count = count,
        enabled = enabled,
    )
}

/** A label with its value at the end, e.g. "Refreshes this hour   3 of 20". */
@Composable
fun ValueListRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    index: Int = 0,
    count: Int = 1,
    onClick: (() -> Unit)? = null,
) {
    ListRow(
        headline = label,
        trailing = {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        onClick = onClick,
        modifier = modifier,
        index = index,
        count = count,
    )
}
