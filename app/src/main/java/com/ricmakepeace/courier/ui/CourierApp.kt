package com.ricmakepeace.courier.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ricmakepeace.courier.MainViewModel
import com.ricmakepeace.courier.Shortcuts
import com.ricmakepeace.courier.data.AppShortcut
import com.ricmakepeace.courier.data.RefreshPlanner
import com.ricmakepeace.courier.ui.Routes.ADD
import com.ricmakepeace.courier.ui.Routes.DETAIL
import com.ricmakepeace.courier.ui.Routes.LIST
import com.ricmakepeace.courier.ui.Routes.SETTINGS
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
fun CourierApp(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val openRequest by vm.openRequest.collectAsStateWithLifecycle()
    val addPrefill by vm.addPrefill.collectAsStateWithLifecycle()
    val aiSuggestion by vm.aiSuggestion.collectAsStateWithLifecycle()
    var route by rememberSaveable { mutableStateOf(LIST) }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val carrierNames = remember(state.carriers) { state.carriers.associate { it.code to it.name } }
    // Follows the window, not the device: folding, unfolding, split screen and rotating all land here.
    val window = currentWindowAdaptiveInfoV2()
    val twoPane = Panes.isTwoPane(
        window.windowSizeClass.minWidthDp,
        window.windowSizeClass.minHeightDp,
        LocalConfiguration.current.smallestScreenWidthDp,
    )
    // A foldable half open like a book: the panes split at the fold rather than straddle it.
    val hinge = window.windowPosture.hingeList.firstOrNull { it.isVertical && it.isSeparating }?.bounds

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            // No point checking in the background for notifications Android won't show.
            vm.setNotifications(false)
            vm.showMessage("Delivery updates are off because notifications aren't allowed. Turn them on in Settings.")
        }
    }
    fun askForNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.refresh(userInitiated = false)
        vm.onResumed()
    }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(state.hasKey) {
        if (state.hasKey && state.notificationsEnabled) askForNotificationsIfNeeded()
    }
    LaunchedEffect(openRequest) {
        openRequest?.let { route = DETAIL + it; vm.consumeOpenRequest() }
    }
    LaunchedEffect(addPrefill) {
        if (addPrefill == null) return@LaunchedEffect
        if (state.hasKey) {
            route = ADD // AddDeliveryScreen fills itself in and consumes it
        } else {
            vm.showMessage("Add your Parcel API key in Settings first.")
            vm.consumeAddPrefill()
            vm.clearAiSuggestion()
        }
    }
    // What's typed in Add is kept while another screen is open (beside the list, tapping a delivery
    // or Settings replaces Add), and dropped only when Add is closed on purpose: cancel, Back, added.
    val savedScreens = rememberSaveableStateHolder()
    fun closeAdd() {
        savedScreens.removeState(ADD)
        if (route == ADD) route = LIST
    }
    // The list's scroll position, saved here because the list moves between the two layouts (and
    // each place has its own list state). Each list starts from it and keeps it up to date.
    val listScroll = rememberSaveable(saver = ListScroll.Saver) { ListScroll() }

    // Leaving the Add screen (cancel, back, added, or another screen beside the list) stops waiting
    // for the barcode scanner, so it never pops up over a different screen; a number already
    // scanned is in Add's kept text. Only a change away from Add counts: a shortcut may start the
    // scanner before Add is first shown.
    var previousRoute by remember { mutableStateOf(route) }
    LaunchedEffect(route) {
        if (previousRoute == ADD && route != ADD) vm.cancelScan()
        // On a phone the list has always opened at the top on the way back from another screen.
        if (!twoPane && previousRoute == LIST && route != LIST) listScroll.reset()
        previousRoute = route
    }
    // Screen changes run through one seekable transition: a tap plays it, a back swipe drives it.
    val mainRoute = Panes.mainRoute(route, twoPane)
    val navigation = remember { SeekableTransitionState(mainRoute) }
    LaunchedEffect(mainRoute) { navigation.animateTo(mainRoute) }
    val navigationScope = rememberCoroutineScope()
    // Read inside the swipe, which outlives the composition it started in: the route can change
    // meanwhile (an add finishing closes Add), and so can the layout (unfolding).
    val currentMainRoute by rememberUpdatedState(mainRoute)
    val currentTwoPane by rememberUpdatedState(twoPane)
    // True while a back swipe drives the transition: it then moves evenly with the finger (a spring
    // would race ahead of it), and finishes or returns at that pace when the swipe ends.
    var swiping by remember { mutableStateOf(false) }

    // Every screen goes back to the list. Predictive back (Material): while the back swipe is held,
    // the screen moves with the finger and the list shows behind it; letting go finishes the move,
    // cancelling puts it back. Only registered off the list, so on the list the system shows its
    // back-to-home preview. Beside the list, "back to the list" empties the second pane.
    PredictiveBackHandler(enabled = route != LIST) { progress ->
        // A swipe that starts while a screen is still settling (people swipe back fast) first
        // finishes that move. Until it ends the transition still counts the old screen as current,
        // so seeking back to the list would seek from the list to itself and show no preview. By
        // then the move is nearly done, so the jump is slight.
        if (navigation.currentState != navigation.targetState) navigation.snapTo(navigation.targetState)
        swiping = true
        var returning = false
        try {
            progress.collect { event -> navigation.seekTo(event.progress, Panes.mainRoute(LIST, currentTwoPane)) }
            if (route == ADD) closeAdd() else route = LIST
        } catch (e: CancellationException) {
            // Cancelled, or cut short by the route changing underneath: settle on the screen the
            // route now names, at the swipe's pace, and only then hand taps back their springs.
            returning = true
            navigationScope.launch {
                try { navigation.animateTo(currentMainRoute) } finally { swiping = false }
            }
            throw e
        } finally {
            // Letting go keeps the target the swipe chose, so its specs stand; taps get springs again.
            if (!returning) swiping = false
        }
    }

    val listScreen = @Composable {
        DeliveryListScreen(
            state = state,
            onOpen = { route = DETAIL + it.id },
            onAdd = { Shortcuts.reportUsed(context, AppShortcut.ADD); route = ADD },
            onSettings = { route = SETTINGS },
            onRefresh = { vm.refresh(userInitiated = true) },
            onDismissUpdate = vm::dismissUpdate,
            selectedId = Panes.selectedId(route, twoPane),
            initialScroll = listScroll.index to listScroll.offset,
            onScrolled = { index, offset ->
                // Not while the saved list is still loading: an empty list would read as "at the top".
                if (state.cacheLoaded) { listScroll.index = index; listScroll.offset = offset }
            },
        )
    }

    // Surface sets the default text colour for the theme (white in dark mode).
    CompositionLocalProvider(LocalTwoPane provides twoPane) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
    PaneLayout(
        twoPane = twoPane,
        hinge = hinge,
        list = listScreen,
        main = {
            // One AnimatedContent for both layouts, always at this spot: when the window changes shape
            // only the list moves, so an open screen (and Add's typed text) is never rebuilt.
            // The theme's spring motion (Material 3 Expressive): screens move with its spatial
            // spring and fade with its effects spring, so navigation matches the rest of the app.
            val springSlide = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
            val springFade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            rememberTransition(navigation, label = "navigation").AnimatedContent(
                transitionSpec = {
                    val slide = if (swiping) tween<IntOffset>(BACK_SWIPE_MS, easing = LinearEasing) else springSlide
                    val fade = if (swiping) tween<Float>(BACK_SWIPE_MS, easing = LinearEasing) else springFade
                    when (Panes.motion(initialState, targetState, twoPane)) {
                        Motion.RISE -> slideInVertically(slide) { it } togetherWith fadeOut(fade)
                        Motion.SINK -> fadeIn(fade) togetherWith slideOutVertically(slide) { it }
                        Motion.BACK -> slideInHorizontally(slide) { -it / 3 } togetherWith slideOutHorizontally(slide) { it }
                        Motion.FORWARD -> slideInHorizontally(slide) { it } togetherWith slideOutHorizontally(slide) { -it / 3 }
                        Motion.FADE -> fadeIn(fade) togetherWith fadeOut(fade)
                        Motion.NONE -> EnterTransition.None togetherWith ExitTransition.None
                    }
                },
            ) { current ->
                when {
                    current == Routes.NOTHING -> NothingOpen(
                        hasDeliveries = state.hasKey && state.visibleDeliveries.isNotEmpty(),
                    )
                    current == ADD -> savedScreens.SaveableStateProvider(ADD) { AddDeliveryScreen(
                        carriers = state.carriers,
                        carriersLoaded = state.carriersLoaded,
                        adding = state.adding,
                        addsLeft = state.addsLeftToday,
                        prefill = addPrefill,
                        onPrefillUsed = vm::consumeAddPrefill,
                        aiSuggestion = aiSuggestion,
                        onAskAi = { vm.enhanceFromText(it) },
                        onAiDone = vm::clearAiSuggestion,
                        scanner = state.scanner,
                        onScan = vm::scanBarcode,
                        onCancel = ::closeAdd,
                        onRetryCarriers = { vm.loadCarriers(force = true) },
                        onSubmit = { vm.addDelivery(it) { closeAdd() } },
                    ) }
                    current == SETTINGS -> SettingsScreen(
                        hasKey = state.hasKey,
                        updateAvailable = state.updateAvailable,
                        keyRejected = state.keyRejected,
                        notificationsEnabled = state.notificationsEnabled,
                        widgetPlaced = state.widgetPlaced,
                        refreshSettings = state.refreshSettings,
                        notificationSettings = state.notificationSettings,
                        onNotificationSettingsChange = vm::setNotificationSettings,
                        nextCheckAt = state.nextCheckAt,
                        closeWatchCount = state.deliveries.count { RefreshPlanner.needsCloseWatch(it, LocalDateTime.now()) },
                        readsUsed = state.readsUsedThisHour,
                        addsLeft = state.addsLeftToday,
                        onBack = { route = LIST },
                        onSaveKey = { vm.saveApiKey(it); route = LIST },
                        onSignOut = { savedScreens.removeState(ADD); vm.signOut() },
                        onToggleNotifications = { on ->
                            vm.setNotifications(on)
                            if (on) askForNotificationsIfNeeded()
                        },
                        onRefreshSettingsChange = vm::setRefreshSettings,
                        aiEnabled = state.aiEnabled,
                        aiSupported = state.aiSupported,
                        aiAvailable = state.aiAvailable,
                        aiChecking = state.aiChecking,
                        aiProblem = state.aiProblem,
                        aiDownloadable = state.aiDownloadable,
                        aiDownload = state.aiDownload,
                        onDownloadAi = vm::downloadAiModel,
                        onToggleAi = vm::setOnDeviceAi,
                    )
                    current.startsWith(DETAIL) -> {
                        val id = current.removePrefix(DETAIL)
                        val delivery = state.visibleDeliveries.firstOrNull { it.id == id }
                        // Opened from a notification before the saved list has loaded: wait a moment.
                        if (delivery == null && !state.cacheLoaded) return@AnimatedContent
                        DeliveryDetailScreen(
                            delivery = delivery,
                            carrierName = delivery?.let { carrierNames[it.carrierCode] },
                            // Demo deliveries are never notified, so they get no mute switch either.
                            notificationsOn = if (state.notificationsEnabled && state.demoDeliveries.none { it.id == id }) {
                                id !in state.mutedDeliveries
                            } else null,
                            onNotificationsChange = { on -> vm.setMuted(id, muted = !on) },
                            onBack = { route = LIST },
                            onMessage = vm::showMessage,
                            shortName = delivery?.let { state.shortTexts[it.description] },
                        )
                    }
                    else -> listScreen()
                }
            }
        },
        snackbar = {
            SnackbarHost(
                snackbar,
                modifier = Modifier
                    .navigationBarsPadding()
                    .imePadding()
                    // Above the list's add button (56 dp FAB + 16 dp margin), as Material places it.
                    // Beside the list it sits under the second pane, away from the button.
                    .padding(bottom = if (Panes.mainHasFab(route, twoPane, state.hasKey)) 72.dp else 0.dp),
            )
        },
    )
    }
    }
}

/**
 * The list's scroll position (first visible item and its offset). Plain fields, not Compose state:
 * scrolling writes them on every frame, and they're only read when a list is created, so nothing
 * needs to redraw when they change. Saved with the rest of the screen's state, read at save time.
 */
internal class ListScroll(var index: Int = 0, var offset: Int = 0) {
    fun reset() {
        index = 0
        offset = 0
    }

    companion object {
        val Saver: Saver<ListScroll, Any> = listSaver<ListScroll, Int>(
            save = { listOf(it.index, it.offset) },
            restore = { ListScroll(it[0], it[1]) },
        )
    }
}

/** The second pane with nothing open: a quiet placeholder, as the list beside it does the talking. */
@Composable
private fun NothingOpen(hasDeliveries: Boolean) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Rounded.Inventory2, contentDescription = null,
            tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(56.dp),
        )
        // Without deliveries (or a key) the list already says what to do; repeating it here would shout.
        if (hasDeliveries) {
            Text(
                "Select a delivery",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

/**
 * One pane: [main] fills the window, as on a phone. Two panes: [list] at the start, [main] beside it
 * and [snackbar] at the bottom of [main], split at a separating hinge if there is one.
 *
 * All four slots are always composed in the same order, so [main]'s content keeps its place in the
 * composition (and its saved state) when the window switches between one pane and two.
 */
@Composable
private fun PaneLayout(
    twoPane: Boolean,
    hinge: Rect?,
    list: @Composable () -> Unit,
    main: @Composable () -> Unit,
    snackbar: @Composable () -> Unit,
) {
    // Hinge bounds come in window coordinates; this layout fills the window, but in split screen
    // or a freeform window it needn't start at the window's edge.
    var originX by remember { mutableIntStateOf(0) }
    val divider = MaterialTheme.colorScheme.outlineVariant
    val slots = listOf(
        @Composable {
            // Each pane only gets the window insets on its own outer edges. Each pane is also one
            // traversal group, so TalkBack reads the whole list, then the second pane, rather than
            // weaving between the two by height.
            if (twoPane) {
                Box(
                    Modifier
                        .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
                        .semantics { isTraversalGroup = true },
                ) { list() }
            }
        },
        // Takes the gap's width: 1 dp, or a hinge's own width (usually none) when split at one.
        @Composable { if (twoPane) Box(Modifier.background(divider)) },
        @Composable {
            Box(
                Modifier
                    .clipToBounds()
                    .semantics { isTraversalGroup = true }
                    .then(
                        if (twoPane) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                        else Modifier,
                    ),
            ) { main() }
        },
        snackbar,
    )
    Layout(
        contents = slots,
        modifier = Modifier.fillMaxSize().onPlaced { originX = it.positionInWindow().x.roundToInt() },
    ) { (listSlot, dividerSlot, mainSlot, snackbarSlot), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val split = if (!twoPane) null else {
            val fold = hinge?.let {
                Panes.fromStart(
                    left = it.left.roundToInt() - originX,
                    right = it.right.roundToInt() - originX,
                    width = width,
                    rtl = layoutDirection == LayoutDirection.Rtl,
                )
            }
            Panes.split(width, Panes.LIST_WIDTH_DP.dp.roundToPx(), 1.dp.roundToPx(), fold?.first, fold?.second)
        }
        val mainStart = split?.let { it.list + it.gap } ?: 0
        val mainWidth = width - mainStart
        val lists = if (split == null) emptyList() else listSlot.map { it.measure(Constraints.fixed(split.list, height)) }
        val dividers = if (split == null) emptyList() else dividerSlot.map { it.measure(Constraints.fixed(split.gap, height)) }
        val mains = mainSlot.map { it.measure(Constraints.fixed(mainWidth, height)) }
        val snackbars = snackbarSlot.map { it.measure(Constraints(maxWidth = mainWidth, maxHeight = height)) }
        layout(width, height) {
            lists.forEach { it.placeRelative(0, 0) }
            dividers.forEach { it.placeRelative(split!!.list, 0) }
            mains.forEach { it.placeRelative(mainStart, 0) }
            snackbars.forEach { it.placeRelative(mainStart + (mainWidth - it.width) / 2, height - it.height) }
        }
    }
}

/** How long a back swipe's transition lasts once let go from the start; while held it follows the finger. */
private const val BACK_SWIPE_MS = 300
