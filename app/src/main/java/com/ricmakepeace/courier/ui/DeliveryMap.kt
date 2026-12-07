package com.ricmakepeace.courier.ui

import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.TextPlaces
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material3.IconButtonDefaults
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryEvent
import com.ricmakepeace.courier.data.GeoPoint
import com.ricmakepeace.courier.data.MapRoute
import com.ricmakepeace.courier.data.PlaceLookup
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.RouteStop
import com.ricmakepeace.courier.data.ScanZones
import com.ricmakepeace.courier.data.tone
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.accumulated
import org.maplibre.android.style.expressions.Expression.all
import org.maplibre.android.style.expressions.Expression.color
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.gt
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.max
import org.maplibre.android.style.expressions.Expression.not
import org.maplibre.android.style.expressions.Expression.switchCase
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.Point
import java.time.ZoneId

// Free OpenStreetMap-based tiles from OpenFreeMap: no account or key.
private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

private const val SRC_LINE = "courier-route-line"
private const val SRC_STOPS = "courier-route-stops"
private const val SRC_SELECTED = "courier-route-selected"
private const val LAYER_STOPS = "courier-stops"
private const val LAYER_LATEST = "courier-latest"
private const val LAYER_CLUSTERS = "courier-clusters"
private const val PROP_INDEX = "i"
private const val PROP_LATEST = "latest"

/** Pins closer than this (in dp-ish map pixels) share one bubble. */
private const val CLUSTER_RADIUS = 24
private const val MAX_FIT_ZOOM = 12.0
/** Zoom for a single stop, and the least zoom when stepping to one. */
private const val STOP_ZOOM = 10.0
private const val WORLD_ZOOM = 2.0
private const val CLUSTER_MAX_ZOOM = 14

/**
 * The map's stops for these events (empty until the places are looked up, or if none are known).
 * Null until the places have been looked up, so a screen can wait before saying there's no map.
 * Call it at screen level, not inside a lazy list item, so scrolling the card away and back
 * doesn't look everything up again and make the card collapse and reappear.
 */
@Composable
fun rememberRouteStops(events: List<DeliveryEvent>): List<RouteStop>? {
    val context = LocalContext.current
    val stops by produceState<List<RouteStop>?>(null, events) {
        val places = PlaceLookup.get(context)
        suspend fun route(aiPlaces: Map<String, String>): List<RouteStop> {
            val names = MapRoute.locationsToLookUp(events, aiPlaces)
            return if (names.isEmpty()) emptyList() else MapRoute.stops(events, places.lookUp(names), aiPlaces)
        }
        val first = route(emptyMap())
        // With the AI switch on, it also gets a go at updates the rules couldn't read.
        val worthAsking = if (DeliveryRepository.get(context).onDeviceAiEnabled) MapRoute.textsWorthAsking(events) else emptyList()
        // A map shows straight away; "no map" waits until the AI has had its go.
        if (first.isNotEmpty() || worthAsking.isEmpty()) value = first
        if (worthAsking.isEmpty()) return@produceState
        val aiPlaces = TextPlaces.get(context).places(worthAsking)
        value = if (aiPlaces.isEmpty()) first else route(aiPlaces)
    }
    return stops
}

/**
 * In place of the map when a delivery has updates but none of them can go on it: says why, so a
 * missing map doesn't look like a fault. [hasPlaces] tells "the carrier names no places" from
 * "its places couldn't be found on the map" (vague names, or no connection for the lookup).
 */
@Composable
fun NoMapNote(hasPlaces: Boolean, modifier: Modifier = Modifier) {
    ListRow(
        headline = "No map for this delivery",
        supporting = if (hasPlaces) "Couldn't find the carrier's places on the map."
        else "The carrier's updates don't say where the parcel has been.",
        leading = { Icon(Icons.Rounded.LocationOff, contentDescription = null) },
        modifier = modifier,
    )
}

/**
 * Where the parcel has been, from the carrier's scan locations (or places named in updates
 * without one, see [MapRoute.placeOf]). Shows nothing until at least
 * one location has coordinates, so deliveries without locations (often Amazon) get no card.
 */
@Composable
fun DeliveryMapCard(delivery: Delivery, stops: List<RouteStop>) {
    if (stops.isEmpty()) return

    var fullScreen by remember { mutableStateOf(false) }
    val accent = delivery.status.color
    val interaction = remember { MutableInteractionSource() }

    Box {
        GroupCard(index = 0, count = 1) {
            Box(Modifier.fillMaxWidth().height(200.dp)) {
                // Paused under the full-screen map, so only one map renders at a time.
                RouteMap(stops, accent, delivery.status, paused = fullScreen, modifier = Modifier.fillMaxSize())
                // The small map is a preview: any tap opens the full-screen one.
                Box(
                    Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = "Map of the route" }
                        .focusOutline(interaction, MaterialTheme.colorScheme.primary, LocalCardShape.current)
                        .clickable(interaction, LocalIndication.current, onClickLabel = "Open map full screen", role = Role.Button) {
                            fullScreen = true
                        },
                )
                // A plain Box, not a Surface: a Surface swallows taps, and a tap on this badge
                // must fall through to the overlay above and open the full-screen map.
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(32.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.OpenInFull, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
    SectionFooter("Approximate, based on the places in the carrier's updates.")

    if (fullScreen) {
        FullScreenMap(delivery, stops, accent, onClose = { fullScreen = false })
    }
}

@Composable
private fun FullScreenMap(delivery: Delivery, stops: List<RouteStop>, accent: Color, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val controller = remember(stops) { RouteMapController(stops) }
        val scanZones = remember(delivery) { ScanZones.of(delivery) }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            RouteMap(stops, accent, delivery.status, controller = controller, modifier = Modifier.fillMaxSize())
            MapButton(
                Icons.Rounded.Close, "Close map", onClose,
                Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp),
            )
            if (stops.size > 1) {
                MapButton(
                    Icons.Rounded.ZoomOutMap, "Show the whole route", controller::showWholeRoute,
                    Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp),
                )
            }
            StopCard(
                controller, stops, scanZones, delivery.status.textColor, delivery.status.label,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
            )
        }
    }
}

/** The selected stop, with ‹ › to step through the route when there's more than one. */
@Composable
private fun StopCard(
    controller: RouteMapController,
    stops: List<RouteStop>,
    /** Each scan's time zone, where known (see [ScanZones]), to label times that aren't in the phone's. */
    scanZones: Map<DeliveryEvent, ZoneId>,
    /** The latest stop's name colour: the status's text tone, readable on the card. */
    latestColor: Color,
    statusLabel: String,
    modifier: Modifier = Modifier,
) {
    val selected = controller.selected
    val stop = stops[selected]
    val multiStop = stops.size > 1
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
    Row(
        Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (multiStop) StepButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous stop", selected > 0) {
            controller.select(selected - 1, move = true)
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = if (multiStop) 4.dp else 12.dp, vertical = 4.dp)
                // Read as one, and read out when ‹ › or a tapped pin changes the stop.
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(
                stop.location,
                style = MaterialTheme.typography.titleMedium,
                color = if (selected == stops.lastIndex) latestColor else MaterialTheme.colorScheme.onSurface,
            )
            val what = stop.event.text.takeIf { it.isNotBlank() }
            val zone = scanZones[stop.event]
            val shown = listOfNotNull(what, Dates.eventDate(stop.event.date, zone)).joinToString(" · ")
            Text(
                shown,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .readAs(shown, listOfNotNull(what, Dates.eventDateSpoken(stop.event.date, zone)).joinToString(" · ")),
            )
            if (multiStop) {
                Text(
                    "Stop ${selected + 1} of ${stops.size} · $statusLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        if (multiStop) StepButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next stop", selected < stops.lastIndex) {
            controller.select(selected + 1, move = true)
        }
    }
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(shapes = IconButtonDefaults.shapes(), onClick = onClick, enabled = enabled) { Icon(icon, label) }
}

@Composable
private fun MapButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SmallFloatingActionButton(
        onClick = onClick,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    ) {
        Icon(icon, contentDescription = label)
    }
}

/**
 * The full-screen map's selected stop, and the camera moves its buttons ask for. The map
 * attaches itself once its style has loaded.
 */
@Stable
private class RouteMapController(private val stops: List<RouteStop>) {
    var selected by mutableIntStateOf(stops.lastIndex)
        private set
    private var map: MapLibreMap? = null
    private var fitPadding = IntArray(4)

    /** The map was closed (e.g. rebuilt for a new status colour): stop using it until the next attach. */
    fun detach() {
        map = null
    }

    fun attach(map: MapLibreMap, fitPadding: IntArray) {
        this.map = map
        this.fitPadding = fitPadding
        highlight()
    }

    fun select(index: Int, move: Boolean) {
        selected = index.coerceIn(stops.indices)
        highlight()
        val map = map ?: return
        if (move) {
            // Close enough that neighbouring stops come apart, without zooming out if already closer.
            val zoom = maxOf(map.cameraPosition.zoom, STOP_ZOOM)
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(stops[selected].point.toLatLng(), zoom), 900)
        }
    }

    fun showWholeRoute() {
        map?.let { it.animateCamera(CameraUpdateFactory.newCameraPosition(routeCamera(it, stops, fitPadding)), 900) }
    }

    private fun highlight() {
        map?.style?.getSourceAs<GeoJsonSource>(SRC_SELECTED)?.setGeoJson(stops[selected].point.toPoint())
    }
}

/**
 * A MapLibre map with the route drawn on it, zoomed to fit. Stops too close to tell apart at the
 * current zoom are drawn as one bubble with a count. Rebuilt if the route changes (e.g. a new scan).
 */
@Composable
private fun RouteMap(
    stops: List<RouteStop>,
    accent: Color,
    /** Whose darker shade outlines the route on the light map. */
    status: DeliveryStatus,
    modifier: Modifier = Modifier,
    /** Given for the full-screen map: gestures, tapping and stepping through stops. Null for the preview. */
    controller: RouteMapController? = null,
    /** Stops drawing (MapView.onPause) while true, e.g. while hidden under the full-screen map. */
    paused: Boolean = false,
) = key(stops, accent) {
    val interactive = controller != null
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current
    // Fixed, not from the theme: the pins, labels and selection ring look the same whatever the
    // wallpaper colours are (the values the map has always used).
    val palette = RoutePalette(
        accent = accent.toArgb(),
        stopFill = if (dark) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt(),
        stopStroke = if (dark) 0xFF8E8E93.toInt() else 0xFF8A8A8E.toInt(),
        text = if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(),
        selected = if (dark) 0xFF5B8CFF.toInt() else 0xFF2F6BFF.toInt(),
        // On the light tiles the colours above fade into water, grass and parks (as low as 1.2:1,
        // WCAG 1.4.11 asks 3:1), so the line and pins get a thin outline in a darker shade of their
        // own hue: the status tones the widget uses for text (StatusTonesTest checks them against
        // the light map's colours). The dark map already passes, so it stays as it was.
        shade = if (dark) null else status.tone.contentLight,
        stopShade = if (dark) null else DeliveryStatus.FROZEN.tone.contentLight,
        selectedShade = if (dark) null else DeliveryStatus.IN_TRANSIT.tone.contentLight,
        // White counts on a coloured bubble are 2.2-4.5:1 in both modes; a halo in the dark shade
        // gives the digits their own background.
        countHalo = status.tone.contentLight,
    )
    val fitPadding = with(density) {
        val side = (if (interactive) 72.dp else 36.dp).roundToPx()
        // Leave room for the stop card at the bottom of the full-screen map.
        val bottom = side + (if (interactive) 140.dp else 0.dp).roundToPx()
        intArrayOf(side, side, side, bottom)
    }
    val tapRadius = with(density) { 20.dp.toPx() }

    val mapView = remember {
        MapLibre.getInstance(context)
        // Texture mode so the map clips to the rounded card and slides with screen transitions.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true)).apply {
            onCreate(null)
            revealWhenDrawn(this)
            if (!interactive) {
                // The preview is a picture under a tappable overlay. TalkBack and the keyboard should
                // land on the overlay, not on MapLibre's own view ("drag with two fingers", which
                // does nothing here) or its attribution button (reachable on the full-screen map).
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                isFocusable = false
                isFocusableInTouchMode = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
        }
    }
    MapLifecycle(mapView, paused)
    if (controller != null) DisposableEffect(mapView) { onDispose { controller.detach() } }

    AndroidView(
        factory = {
            mapView.getMapAsync { map ->
                map.uiSettings.apply {
                    setAllGesturesEnabled(interactive)
                    isRotateGesturesEnabled = false
                    isTiltGesturesEnabled = false
                    isCompassEnabled = false
                    isLogoEnabled = false
                    // OpenStreetMap's licence needs the attribution; keep the (i) button.
                    isAttributionEnabled = true
                }
                map.setStyle(Style.Builder().fromUri(if (dark) STYLE_DARK else STYLE_LIGHT)) { style ->
                    // Offline or slow tiles: show the route anyway rather than an empty card.
                    mapView.postDelayed({ reveal(mapView) }, MAP_REVEAL_ANYWAY_MS)
                    addRoute(style, stops, palette)
                    map.moveCamera(CameraUpdateFactory.newCameraPosition(routeCamera(map, stops, fitPadding)))
                    controller?.attach(map, fitPadding)
                }
                if (controller != null) {
                    map.addOnMapClickListener { latLng ->
                        val p = map.projection.toScreenLocation(latLng)
                        val box = RectF(p.x - tapRadius, p.y - tapRadius, p.x + tapRadius, p.y + tapRadius)
                        val cluster = map.queryRenderedFeatures(box, LAYER_CLUSTERS).firstOrNull()
                        val source = map.style?.getSourceAs<GeoJsonSource>(SRC_STOPS)
                        if (cluster != null && source != null) {
                            val expansion = source.getClusterExpansionZoom(cluster)
                            if (expansion > CLUSTER_MAX_ZOOM) {
                                // Stops at the same spot (a return to a hub, or two vague "London"s)
                                // never come apart: each tap selects the next of them instead.
                                val inBubble = source.getClusterLeaves(cluster, 100, 0).features().orEmpty()
                                    .mapNotNull { it.getNumberProperty(PROP_INDEX)?.toInt() }
                                    .sortedDescending()
                                if (inBubble.isNotEmpty()) {
                                    val next = inBubble.indexOf(controller.selected) + 1
                                    controller.select(inBubble[next % inBubble.size], move = false)
                                }
                            } else {
                                // Zoom in until the bubble's stops come apart.
                                val centre = (cluster.geometry() as? Point)?.toLatLng()
                                if (centre != null) {
                                    map.animateCamera(CameraUpdateFactory.newLatLngZoom(centre, expansion + 0.5), 700)
                                }
                            }
                            return@addOnMapClickListener true
                        }
                        val hit = map.queryRenderedFeatures(box, LAYER_LATEST, LAYER_STOPS)
                            .firstOrNull()?.getNumberProperty(PROP_INDEX)?.toInt()
                        if (hit != null) controller.select(hit, move = false)
                        hit != null
                    }
                }
            }
            mapView
        },
        modifier = modifier,
    )
}

private class RoutePalette(
    val accent: Int,
    val stopFill: Int,
    val stopStroke: Int,
    val text: Int,
    val selected: Int,
    /** Outline of the line, the latest pin and its bubble; null for none. */
    val shade: Int?,
    /** Outline of the other pins and bubbles; null for none. */
    val stopShade: Int?,
    /** Edges of the selection ring; null for none. */
    val selectedShade: Int?,
    /** Halo behind the count on the latest stop's bubble. */
    val countHalo: Int,
)

private fun addRoute(style: Style, stops: List<RouteStop>, c: RoutePalette) {
    val points = stops.map { it.point.toPoint() }
    val features = points.mapIndexed { i, point ->
        Feature.fromGeometry(point).apply {
            addNumberProperty(PROP_INDEX, i)
            addNumberProperty(PROP_LATEST, if (i == stops.lastIndex) 1 else 0)
        }
    }

    // Split at the ±180° meridian so a trans-Pacific leg doesn't run across the whole world.
    val lines = MapRoute.routeSegments(stops.map { it.point })
        .filter { it.size > 1 }
        .map { segment -> LineString.fromLngLats(segment.map { it.toPoint() }) }
    style.addSource(GeoJsonSource(SRC_LINE, FeatureCollection.fromFeatures(
        if (lines.isEmpty()) emptyList() else listOf(Feature.fromGeometry(MultiLineString.fromLineStrings(lines))),
    )))
    style.addSource(GeoJsonSource(
        SRC_STOPS, FeatureCollection.fromFeatures(features),
        GeoJsonOptions()
            .withCluster(true)
            .withClusterRadius(CLUSTER_RADIUS)
            .withClusterMaxZoom(CLUSTER_MAX_ZOOM)
            // A bubble holding the latest stop is drawn in the status colour.
            .withClusterProperty(PROP_LATEST, max(accumulated(), get(PROP_LATEST)), get(PROP_LATEST)),
    ))

    val isCluster = has("point_count")
    val holdsLatest = gt(get(PROP_LATEST), literal(0))
    val white = android.graphics.Color.WHITE
    fun latestOr(latest: Int, other: Int) = switchCase(holdsLatest, color(latest), color(other))

    // Casing: a wider solid line underneath, showing 1 px each side of the dashed line.
    c.shade?.let { shade ->
        style.addLayer(LineLayer("courier-line-casing", SRC_LINE).withProperties(
            lineColor(shade), lineWidth(5f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ))
    }
    style.addLayer(LineLayer("courier-line", SRC_LINE).withProperties(
        lineColor(c.accent), lineWidth(3f), lineOpacity(0.8f), lineDasharray(arrayOf(2f, 1.5f)),
        lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
    ))
    // The latest stop's soft glow goes under the outlines, so it can't lighten them.
    style.addLayer(CircleLayer("courier-latest-halo", SRC_STOPS).withFilter(holdsLatest).withProperties(
        circleRadius(switchCase(isCluster, literal(18f), literal(14f))), circleColor(c.accent), circleOpacity(0.25f),
    ))
    // Each pin's outline: a disc 1.5 px wider than the pin (radius plus stroke) drawn under it.
    if (c.shade != null && c.stopShade != null) {
        style.addLayer(CircleLayer("courier-pin-casing", SRC_STOPS).withProperties(
            circleRadius(switchCase(isCluster, literal(14.5f), holdsLatest, literal(11.5f), literal(8.5f))),
            circleColor(latestOr(c.shade, c.stopShade)),
        ))
    }
    style.addLayer(CircleLayer(LAYER_STOPS, SRC_STOPS).withFilter(all(not(isCluster), not(holdsLatest))).withProperties(
        circleRadius(5f), circleColor(c.stopFill), circleStrokeColor(c.stopStroke), circleStrokeWidth(2f),
    ))
    style.addLayer(CircleLayer(LAYER_LATEST, SRC_STOPS).withFilter(all(not(isCluster), holdsLatest)).withProperties(
        circleRadius(7.5f), circleColor(c.accent), circleStrokeColor(white), circleStrokeWidth(2.5f),
    ))
    style.addLayer(CircleLayer(LAYER_CLUSTERS, SRC_STOPS).withFilter(isCluster).withProperties(
        circleRadius(11f),
        circleColor(latestOr(c.accent, c.stopFill)),
        circleStrokeColor(latestOr(white, c.stopStroke)),
        circleStrokeWidth(2f),
    ))
    style.addLayer(SymbolLayer("courier-cluster-count", SRC_STOPS).withFilter(isCluster).withProperties(
        textField(get("point_count_abbreviated")),
        textFont(arrayOf("Noto Sans Bold")),
        textSize(12f),
        textColor(latestOr(white, c.text)),
        textHaloColor(latestOr(c.countHalo, android.graphics.Color.TRANSPARENT)),
        textHaloWidth(1.5f),
        textAllowOverlap(true),
        textIgnorePlacement(true),
    ))
    // A ring around the stop shown in the full-screen card; empty until the controller picks one.
    style.addSource(GeoJsonSource(SRC_SELECTED, FeatureCollection.fromFeatures(emptyList())))
    // A wider ring under the selection ring, showing 1 px of the darker blue at each edge.
    c.selectedShade?.let { shade ->
        style.addLayer(CircleLayer("courier-selected-casing", SRC_SELECTED).withProperties(
            circleRadius(14f), circleOpacity(0f), circleStrokeColor(shade), circleStrokeWidth(4.5f),
        ))
    }
    style.addLayer(CircleLayer("courier-selected", SRC_SELECTED).withProperties(
        circleRadius(15f), circleOpacity(0f), circleStrokeColor(c.selected), circleStrokeWidth(2.5f),
    ))
}

/** The camera that fits the whole route, without zooming in to street level for nearby scans. */
private fun routeCamera(map: MapLibreMap, stops: List<RouteStop>, padding: IntArray): CameraPosition {
    val latLngs = stops.map { it.point.toLatLng() }
    if (latLngs.size == 1) return CameraPosition.Builder().target(latLngs[0]).zoom(STOP_ZOOM).build()
    val bounds = LatLngBounds.Builder().includes(latLngs).build()
    val fitted = map.getCameraForLatLngBounds(bounds, padding)
        ?: return CameraPosition.Builder().target(bounds.center).zoom(WORLD_ZOOM).build()
    return if (fitted.zoom > MAX_FIT_ZOOM) CameraPosition.Builder(fitted).zoom(MAX_FIT_ZOOM).build() else fitted
}

private fun GeoPoint.toLatLng() = LatLng(lat, lon)
private fun GeoPoint.toPoint(): Point = Point.fromLngLat(lon, lat)
private fun Point.toLatLng() = LatLng(latitude(), longitude())

/** How long the map takes to fade in once drawn. */
private const val MAP_FADE_MS = 250L
/** The longest a map stays hidden after its style loads, waiting for its tiles. */
private const val MAP_REVEAL_ANYWAY_MS = 1500L

/**
 * A new map draws its route straight away but its streets only once the tiles arrive, so it
 * showed as a pale box with a line on it while the screen slid in. Until it has drawn everything
 * it stays see-through (the card behind shows), then fades in.
 */
private fun revealWhenDrawn(mapView: MapView) {
    mapView.alpha = 0f
    mapView.addOnDidFinishRenderingMapListener { fully -> if (fully) reveal(mapView) }
}

/** Fades [mapView] in, once: it fires again on later redraws, which only see an alpha above 0. */
private fun reveal(mapView: MapView) {
    if (mapView.alpha == 0f) mapView.animate().alpha(1f).setDuration(MAP_FADE_MS)
}

/** Keeps MapView.onResume/onPause paired, whichever of the screen or [MapLifecycle]'s `paused` asks. */
private class MapResumeState(private val mapView: MapView) {
    var resumed = false
        private set

    fun set(resume: Boolean) {
        if (resume == resumed) return
        resumed = resume
        if (resume) mapView.onResume() else mapView.onPause()
    }
}

/**
 * Passes the screen's lifecycle on to the MapView, and tears it down when it leaves the screen.
 * The map only draws while the screen is resumed and [paused] is false.
 */
@Composable
private fun MapLifecycle(mapView: MapView, paused: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resumeState = remember(mapView) { MapResumeState(mapView) }
    val currentPaused by rememberUpdatedState(paused)
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> resumeState.set(!currentPaused)
                Lifecycle.Event.ON_PAUSE -> resumeState.set(false)
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            resumeState.set(false)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }
    // Pause or resume when [paused] changes while the screen stays resumed.
    SideEffect { resumeState.set(!paused && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
}
