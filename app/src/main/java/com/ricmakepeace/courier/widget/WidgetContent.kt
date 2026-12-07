package com.ricmakepeace.courier.widget

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.components.CircleIconButton
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.ricmakepeace.courier.MainActivity
import com.ricmakepeace.courier.R
import com.ricmakepeace.courier.data.CourierDarkColors
import com.ricmakepeace.courier.data.CourierLightColors
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.tone

/** For the widget's extras: the same keys MainActivity reads. */
internal val DeliveryIdKey = ActionParameters.Key<String>(MainActivity.EXTRA_DELIVERY_ID)
internal val AddDeliveryKey = ActionParameters.Key<Boolean>(MainActivity.EXTRA_ADD_DELIVERY)

/** What a tap on a delivery carries: its id, so each row opens its own detail screen. */
internal fun deliveryParameters(id: String): ActionParameters = actionParametersOf(DeliveryIdKey to id)

/** What a tap on the add button carries. */
internal fun addParameters(): ActionParameters = actionParametersOf(AddDeliveryKey to true)

/** The widget's taps; tests swap in actions they can inspect. */
internal interface WidgetActions {
    fun openApp(): Action
    fun openDelivery(id: String): Action
    fun openAdd(): Action
}

/** Every tap opens MainActivity (with a delivery id, or the add screen, or just the app). */
internal object AppWidgetActions : WidgetActions {
    override fun openApp(): Action = actionStartActivity<MainActivity>()
    override fun openDelivery(id: String): Action = actionStartActivity<MainActivity>(deliveryParameters(id))
    override fun openAdd(): Action = actionStartActivity<MainActivity>(addParameters())
}

internal val LocalWidgetActions = staticCompositionLocalOf<WidgetActions> { AppWidgetActions }

/** Courier's own schemes where Android has no wallpaper colours (before 12), as in the app. */
private val FallbackColors = ColorProviders(light = CourierLightColors, dark = CourierDarkColors)

/** Material 3 for widgets: wallpaper (dynamic) colours on Android 12+, Courier's blue scheme before. */
@Composable
internal fun WidgetTheme(content: @Composable () -> Unit) {
    GlanceTheme(colors = if (Build.VERSION.SDK_INT >= 31) GlanceTheme.colors else FallbackColors, content = content)
}

/*
 * The widget's surface (R.color.widget_surface) and its row tiles (the widget_tile_* drawables,
 * filled with R.color.widget_surface_container, a role Glance's theme lacks) come from
 * widget_colors.xml in res/values and its -night, -v31 and -v34 variants: the system's wallpaper
 * tones on Android 12+ (its own Material 3 roles on 14+), the app's fallback scheme before. The
 * launcher resolves them, so they follow its light or dark mode. Text colours come from GlanceTheme.
 */

private fun statusContent(status: DeliveryStatus) = status.tone.let { ColorProvider(day = Color(it.contentLight), night = Color(it.contentDark)) }
private fun statusContainer(status: DeliveryStatus) = status.tone.let { ColorProvider(day = Color(it.containerLight), night = Color(it.containerDark)) }

private val DeliveryStatus.iconRes: Int
    get() = when (this) {
        DeliveryStatus.DELIVERED -> R.drawable.widget_ic_check
        DeliveryStatus.IN_TRANSIT -> R.drawable.widget_ic_local_shipping
        DeliveryStatus.OUT_FOR_DELIVERY -> R.drawable.widget_ic_trolley
        DeliveryStatus.READY_FOR_PICKUP -> R.drawable.widget_ic_storefront
        DeliveryStatus.INFO_RECEIVED -> R.drawable.widget_ic_inventory_2
        DeliveryStatus.FAILED_ATTEMPT -> R.drawable.widget_ic_error_outline
        DeliveryStatus.EXCEPTION -> R.drawable.widget_ic_warning
        DeliveryStatus.FROZEN -> R.drawable.widget_ic_ac_unit
        DeliveryStatus.NOT_FOUND -> R.drawable.widget_ic_hourglass_empty
    }

/** A group's tile shape: large outer corners, small ones where tiles meet (the app's GroupCard). */
private fun tileShape(index: Int, count: Int): Int = when {
    count == 1 -> R.drawable.widget_tile_single
    index == 0 -> R.drawable.widget_tile_top
    index == count - 1 -> R.drawable.widget_tile_bottom
    else -> R.drawable.widget_tile_middle
}

/**
 * The whole widget, laid out for the size being drawn ([LocalSize]) at the user's [fontScale]
 * (see [WidgetLayout]: rows wrap their text, and only as many are drawn as fit).
 */
@Composable
internal fun WidgetContent(model: WidgetModel, fontScale: Float = 1f) {
    val layout = WidgetLayout(LocalSize.current, fontScale)
    val actions = LocalWidgetActions.current
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(R.color.widget_surface)
            .then(if (Build.VERSION.SDK_INT >= 31) GlanceModifier.cornerRadius(android.R.dimen.system_app_widget_background_radius) else GlanceModifier)
            .clickable(actions.openApp())
            .padding(layout.padding.dp),
    ) {
        when {
            model is WidgetModel.KeyRejected -> Message("Parcel rejected the API key", "Open Courier to check it", layout)
            model !is WidgetModel.Connected -> Message("Connect Courier to Parcel", "Open Courier to add your API key", layout)
            layout.large -> LargeLayout(model, layout)
            layout.medium -> MediumLayout(model, layout)
            else -> SmallLayout(model, layout)
        }
    }
}

@Composable
private fun LargeLayout(model: WidgetModel.Connected, layout: WidgetLayout) {
    val shown = model.active.take(layout.rows)
    Column(GlanceModifier.fillMaxSize()) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.defaultWeight()) {
                Text(
                    "Deliveries",
                    style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = GlanceTheme.colors.onSurface),
                    maxLines = 1,
                )
                Text(model.subtitle(shown.size), style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurfaceVariant), maxLines = 1)
            }
            CircleIconButton(
                imageProvider = ImageProvider(R.drawable.widget_ic_add),
                contentDescription = "Add delivery",
                onClick = LocalWidgetActions.current.openAdd(),
                backgroundColor = GlanceTheme.colors.secondaryContainer,
                contentColor = GlanceTheme.colors.onSecondaryContainer,
            )
        }
        Spacer(GlanceModifier.height(8.dp))
        if (shown.isEmpty()) {
            EmptyState(model, GlanceModifier.defaultWeight(), layout)
        } else {
            Rows(shown, compact = false)
            Spacer(GlanceModifier.defaultWeight())
            model.footer(shown.size)?.let {
                Text(
                    it,
                    style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurfaceVariant),
                    maxLines = 1,
                    modifier = GlanceModifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun MediumLayout(model: WidgetModel.Connected, layout: WidgetLayout) {
    if (model.active.isEmpty()) {
        EmptyState(model, GlanceModifier.fillMaxSize(), layout)
    } else {
        // More on the way than fit: a "+2" under the last row's "when", so no row is given up for it.
        val shown = model.active.take(layout.rows)
        Rows(shown, compact = true, more = model.moreLabel(shown.size))
    }
}

/** The next delivery on its own: status top-left, when top-right, name and status at the bottom. */
@Composable
private fun SmallLayout(model: WidgetModel.Connected, layout: WidgetLayout) {
    val next = model.active.firstOrNull()
    if (next == null) {
        val last = model.lastDelivered
        when {
            model.neverLoaded -> Message("Open Courier to load your deliveries", null, layout)
            last != null -> Message("No deliveries on the way", "Last: ${last.name}", layout)
            else -> Message("No deliveries on the way", null, layout)
        }
        return
    }
    Column(
        GlanceModifier
            .fillMaxSize()
            .clickable(LocalWidgetActions.current.openDelivery(next.id))
            .semantics { contentDescription = next.description },
    ) {
        Row(GlanceModifier.fillMaxWidth()) {
            StatusCircle(next.status, layout.smallCircle)
            Spacer(GlanceModifier.defaultWeight())
            next.whenShort?.let {
                Text(it, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = statusContent(next.status)), maxLines = 1)
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        Text(
            next.name,
            style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = GlanceTheme.colors.onSurface),
            maxLines = layout.smallNameLines,
        )
        if (layout.smallShowsStatus) {
            Text(next.status.label, style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurfaceVariant), maxLines = 1)
        }
    }
}

/** Rows as one grouped block: tonal tiles 2 dp apart, rounded at the ends. */
@Composable
private fun Rows(rows: List<WidgetRow>, compact: Boolean, more: MoreLabel? = null) {
    Column(GlanceModifier.fillMaxWidth()) {
        rows.forEachIndexed { i, row ->
            if (i > 0) Spacer(GlanceModifier.height(WidgetLayout.ROW_GAP.dp))
            DeliveryRow(row, tileShape(i, rows.size), compact, more.takeIf { i == rows.size - 1 })
        }
    }
}

/**
 * One delivery. Its height follows the text (sp), so a larger font size makes it taller, never
 * clipped. [more] ("+2") sits under the "when" text: two 12 sp lines beside the two text lines,
 * so it never makes the row taller (see [WidgetLayout.moreFitsInRow]).
 */
@Composable
private fun DeliveryRow(row: WidgetRow, shape: Int, compact: Boolean, more: MoreLabel? = null) {
    val vertical = if (compact) WidgetLayout.COMPACT_ROW_PADDING else WidgetLayout.LARGE_ROW_PADDING
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(ImageProvider(shape))
            .clickable(LocalWidgetActions.current.openDelivery(row.id))
            .semantics { contentDescription = if (more == null) row.description else "${row.description}. ${more.spoken}" }
            .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = vertical.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusCircle(row.status, if (compact) 32 else 36)
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(
                row.name,
                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = GlanceTheme.colors.onSurface),
                maxLines = 1,
            )
            Text(row.update, style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurfaceVariant), maxLines = 1)
        }
        if (row.whenShort != null || more != null) {
            Spacer(GlanceModifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                row.whenShort?.let {
                    Text(it, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = statusContent(row.status)), maxLines = 1)
                }
                more?.let {
                    Text(
                        it.text,
                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = GlanceTheme.colors.onSurfaceVariant),
                        maxLines = 1,
                        modifier = GlanceModifier.semantics { contentDescription = it.spoken },
                    )
                }
            }
        }
    }
}

/** The status icon in its tone on a circle of the matching container tone. The row's description says the status. */
@Composable
private fun StatusCircle(status: DeliveryStatus, sizeDp: Int) {
    Box(
        modifier = GlanceModifier
            .size(sizeDp.dp)
            .background(ImageProvider(R.drawable.widget_circle), colorFilter = ColorFilter.tint(statusContainer(status))),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(status.iconRes),
            contentDescription = null,
            colorFilter = ColorFilter.tint(statusContent(status)),
            modifier = GlanceModifier.size((sizeDp * 0.55f).dp),
        )
    }
}

/** Nothing on the way: a short line, and the last delivered one as a row if there's room for it. */
@Composable
private fun EmptyState(model: WidgetModel.Connected, modifier: GlanceModifier, layout: WidgetLayout) {
    Column(modifier.fillMaxWidth()) {
        Box(GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
            Message(if (model.neverLoaded) "Open Courier to load your deliveries" else "No deliveries on the way", null, layout)
        }
        val last = model.lastDelivered
        if (last != null && layout.emptyShowsLastDelivered) DeliveryRow(last, R.drawable.widget_tile_single, compact = !layout.large)
    }
}

@Composable
private fun Message(title: String, detail: String?, layout: WidgetLayout) {
    Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = TextStyle(
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = GlanceTheme.colors.onSurface,
                textAlign = TextAlign.Center,
            ),
            maxLines = layout.messageTitleLines,
        )
        if (detail != null && layout.messageShowsDetail) {
            Text(
                detail,
                style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurfaceVariant, textAlign = TextAlign.Center),
                maxLines = 2,
                modifier = GlanceModifier.padding(top = 4.dp),
            )
        }
    }
}
