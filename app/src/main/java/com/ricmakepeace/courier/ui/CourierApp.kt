package com.ricmakepeace.courier.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ricmakepeace.courier.MainViewModel
import com.ricmakepeace.courier.Shortcuts
import com.ricmakepeace.courier.data.AppShortcut
import com.ricmakepeace.courier.data.RefreshPlanner
import java.time.LocalDateTime

private const val LIST = "list"
private const val ADD = "add"
private const val SETTINGS = "settings"
private const val DETAIL = "detail:"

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
    // Leaving the Add screen (cancel, back, added) stops waiting for the barcode scanner. Only a
    // change away from Add counts: a shortcut may start the scanner before Add is first shown.
    var previousRoute by remember { mutableStateOf(route) }
    LaunchedEffect(route) {
        if (previousRoute == ADD && route != ADD) vm.cancelScan()
        previousRoute = route
    }
    // Every screen goes back to the list. With predictive back (enableOnBackInvokedCallback) this
    // callback is only registered off the list, so on the list the system shows its back-to-home preview.
    BackHandler(enabled = route != LIST) { route = LIST }

    // Surface sets the default text colour for the theme (white in dark mode).
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = route,
            transitionSpec = {
                when {
                    targetState == ADD -> slideInVertically { it } togetherWith fadeOut()
                    initialState == ADD -> fadeIn() togetherWith slideOutVertically { it }
                    targetState == LIST -> slideInHorizontally { -it / 3 } togetherWith slideOutHorizontally { it }
                    else -> slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 3 }
                }
            },
            label = "navigation",
        ) { current ->
            when {
                current == ADD -> AddDeliveryScreen(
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
                    onCancel = { route = LIST },
                    onRetryCarriers = { vm.loadCarriers(force = true) },
                    onSubmit = { vm.addDelivery(it) { route = LIST } },
                )
                current == SETTINGS -> SettingsScreen(
                    hasKey = state.hasKey,
                    notificationsEnabled = state.notificationsEnabled,
                    refreshSettings = state.refreshSettings,
                    notificationSettings = state.notificationSettings,
                    onNotificationSettingsChange = vm::setNotificationSettings,
                    nextCheckAt = state.nextCheckAt,
                    closeWatchCount = state.deliveries.count { RefreshPlanner.needsCloseWatch(it, LocalDateTime.now()) },
                    readsUsed = state.readsUsedThisHour,
                    addsLeft = state.addsLeftToday,
                    onBack = { route = LIST },
                    onSaveKey = { vm.saveApiKey(it); route = LIST },
                    onSignOut = { vm.signOut() },
                    onToggleNotifications = { on ->
                        vm.setNotifications(on)
                        if (on) askForNotificationsIfNeeded()
                    },
                    onRefreshSettingsChange = vm::setRefreshSettings,
                    aiEnabled = state.aiEnabled,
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
                else -> DeliveryListScreen(
                    state = state,
                    onOpen = { route = DETAIL + it.id },
                    onAdd = { Shortcuts.reportUsed(context, AppShortcut.ADD); route = ADD },
                    onSettings = { route = SETTINGS },
                    onRefresh = { vm.refresh(userInitiated = true) },
                )
            }
        }
        SnackbarHost(
            snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                // Above the list's add button (56 dp FAB + 16 dp margin), as Material places it.
                .padding(bottom = if (route == LIST && state.hasKey) 72.dp else 0.dp),
        )
    }
    }
}
