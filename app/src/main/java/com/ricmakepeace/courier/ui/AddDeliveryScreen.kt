package com.ricmakepeace.courier.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.ricmakepeace.courier.data.Carrier
import com.ricmakepeace.courier.data.CarrierDetector
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.ExtractedDelivery
import com.ricmakepeace.courier.data.NewDelivery
import com.ricmakepeace.courier.data.TrackingMatch

@Composable
fun AddDeliveryScreen(
    carriers: List<Carrier>,
    carriersLoaded: Boolean,
    adding: Boolean,
    addsLeft: Int,
    /** A tracking number shared from another app; filled in once, then [onPrefillUsed] is called. */
    prefill: TrackingMatch?,
    onPrefillUsed: () -> Unit,
    /** Details the on-device AI found in shared or copied text (null when it's off or found nothing). */
    aiSuggestion: ExtractedDelivery?,
    /** Lets the on-device AI read the copied text behind the paste chip, if it's switched on. */
    onAskAi: (String) -> Unit,
    /** The suggestion was used, or the screen closed: drop it and stop any AI work. */
    onAiDone: () -> Unit,
    onCancel: () -> Unit,
    onRetryCarriers: () -> Unit,
    onSubmit: (NewDelivery) -> Unit,
) {
    var description by rememberSaveable { mutableStateOf("") }
    var tracking by rememberSaveable { mutableStateOf("") }
    /** Set only when the user picks a carrier themselves; until then it's guessed from the number. */
    var pickedCode by rememberSaveable { mutableStateOf<String?>(null) }
    var postcode by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var confirmOnOtherDevices by rememberSaveable { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }

    /** Fills in a found number. The carrier is only "picked" when it differs from the format's best guess. */
    fun fillFrom(match: TrackingMatch) {
        tracking = match.trackingNumber
        val code = match.carrierCode
        val best = CarrierDetector.guess(match.trackingNumber, carriers).firstOrNull()?.code
            ?: CarrierDetector.guess(match.trackingNumber).firstOrNull()
        pickedCode = if (code != null && code != best) code else null
    }

    LaunchedEffect(prefill) {
        if (prefill != null) {
            if (prefill.trackingNumber.isNotEmpty()) fillFrom(prefill)
            onPrefillUsed()
        }
    }

    // The on-device AI answers a second or two after the format rules. It only fills fields that
    // are still empty, so it never overwrites the rules' result or anything typed meanwhile.
    LaunchedEffect(aiSuggestion) {
        val s = aiSuggestion ?: return@LaunchedEffect
        if (tracking.isBlank() && s.trackingNumber != null) {
            fillFrom(TrackingMatch(s.trackingNumber, s.carrierCode))
        } else if (pickedCode == null && s.carrierCode != null && carriers.any { it.code == s.carrierCode } &&
            CarrierDetector.guess(tracking, carriers).isEmpty()
        ) {
            pickedCode = s.carrierCode
        }
        if (description.isBlank()) s.description?.let { description = it }
        if (postcode.isBlank()) s.postcode?.let { postcode = it }
        onAiDone()
    }
    DisposableEffect(Unit) { onDispose { onAiDone() } }

    // Offer a tracking number on the clipboard. Android only lets the focused window read the
    // clipboard, so check whenever the window gains focus (opening the screen, coming back to the app).
    val context = LocalContext.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val clipboard = remember { ClipboardWatcher(context) }
    var clipMatch by remember { mutableStateOf<ClipOffer?>(null) }
    LaunchedEffect(windowFocused, tracking.isBlank()) {
        if (windowFocused && tracking.isBlank()) clipboard.newMatch(carriers)?.let { clipMatch = it }
    }

    val guesses = remember(tracking, carriers) { CarrierDetector.guess(tracking, carriers) }
    val carrier = if (pickedCode != null) carriers.firstOrNull { it.code == pickedCode } else guesses.firstOrNull()
    val detected = pickedCode == null && carrier != null
    val canSubmit = !adding && addsLeft > 0 &&
        description.isNotBlank() && tracking.isNotBlank() && carrier != null &&
        (!carrier.requiresPostcode || postcode.isNotBlank()) &&
        (!carrier.requiresEmail || email.isNotBlank())

    fun submit() {
        val c = carrier ?: return
        onSubmit(
            NewDelivery(
                trackingNumber = tracking.trim(),
                carrierCode = c.code,
                description = description.trim(),
                postcode = postcode.trim().takeIf { c.showsPostcode && it.isNotEmpty() },
                email = email.trim().takeIf { c.showsEmail && it.isNotEmpty() },
                sendPushConfirmation = confirmOnOtherDevices,
            ),
        )
    }

    Scaffold(
        topBar = {
            NavBar(
                title = "Add Delivery",
                backLabel = "Cancel",
                onBack = onCancel,
                actionLabel = "Add",
                actionEnabled = canSubmit,
                actionBusy = adding,
                onAction = ::submit,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp),
        ) {
            SectionHeader("Package")
            InsetCard(Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    placeholder = { Text("e.g. New headphones") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                val offer = clipMatch?.takeIf { tracking.isBlank() }
                if (offer != null) {
                    AssistChip(
                        onClick = { fillFrom(offer.match); onAskAi(offer.text); clipMatch = null },
                        label = { Text("Paste ${offer.match.trackingNumber}") },
                        leadingIcon = { Icon(Icons.Rounded.ContentPaste, null, Modifier.size(AssistChipDefaults.IconSize), tint = MaterialTheme.colorScheme.primary) },
                        colors = AssistChipDefaults.assistChipColors(labelColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                OutlinedTextField(
                    value = tracking,
                    onValueChange = { tracking = it },
                    label = { Text("Tracking number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        keyboardType = KeyboardType.Ascii,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }

            SectionHeader("Carrier")
            GroupedItem(index = 0, count = 1) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = carriers.isNotEmpty()) { picking = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                carrier != null -> carrier.name
                                carriers.isEmpty() && !carriersLoaded -> "Loading carriers…"
                                carriers.isEmpty() -> "Couldn't load carriers"
                                else -> "Choose carrier"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (carrier != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (detected) {
                            val others = guesses.drop(1).joinToString(", ") { it.name }
                            Text(
                                if (others.isEmpty()) "Detected from the tracking number"
                                else "Detected from the tracking number · could also be $others",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (carriers.isEmpty() && carriersLoaded) {
                        TextButton(onClick = onRetryCarriers) { Text("Retry") }
                    } else {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
                    }
                }
            }

            if (carrier != null && (carrier.showsPostcode || carrier.showsEmail)) {
                SectionHeader("Needed by ${carrier.name}")
                InsetCard(Modifier.padding(16.dp)) {
                    if (carrier.showsPostcode) {
                        OutlinedTextField(
                            value = postcode,
                            onValueChange = { postcode = it },
                            label = { Text(if (carrier.requiresPostcode) "Postcode" else "Postcode (optional)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (carrier.showsEmail) {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text(if (carrier.requiresEmail) "Order email" else "Order email (optional)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth().padding(top = if (carrier.showsPostcode) 8.dp else 0.dp),
                        )
                    }
                }
            }

            SectionHeader("Options")
            GroupedItem(index = 0, count = 1) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Confirm on my Apple devices", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Parcel sends a notification to your iPhone/Mac once it's added",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = confirmOnOtherDevices, onCheckedChange = { confirmOnOtherDevices = it })
                }
            }
            SectionFooter(
                if (addsLeft > 0) "$addsLeft of ${DeliveryRepository.ADD_LIMIT} additions left today (Parcel's limit)."
                else "You've used today's ${DeliveryRepository.ADD_LIMIT} additions. Add it on your Mac, or try tomorrow.",
            )
        }
    }

    if (picking) {
        CarrierPicker(
            carriers = carriers,
            suggested = guesses,
            selected = carrier?.code,
            onPick = { pickedCode = it.code; picking = false },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun CarrierPicker(
    carriers: List<Carrier>,
    /** Guessed from the tracking number; listed first. */
    suggested: List<Carrier>,
    selected: String?,
    onPick: (Carrier) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(query, carriers) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) carriers
        else carriers.filter { c ->
            c.name.lowercase().contains(q) || c.code.lowercase() == q || c.otherNames.any { it.lowercase().contains(q) }
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Full-screen dialogs get their own window: match status-bar icon colour to the theme.
        val view = LocalView.current
        val dark = isSystemInDarkTheme()
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                WindowCompat.getInsetsController(w, w.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        Scaffold(
            topBar = { NavBar(title = "Carrier", backLabel = "Cancel", onBack = onDismiss) },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search ${carriers.size} carriers") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
                val showSuggested = query.isBlank() && suggested.isNotEmpty()
                LazyColumn(Modifier.fillMaxSize()) {
                    if (showSuggested) {
                        item(key = "h-suggested") { SectionHeader("Suggested for this number") }
                        itemsIndexed(suggested, key = { _, c -> "s-" + c.code }) { i, c ->
                            GroupedItem(index = i, count = suggested.size) { CarrierRow(c, c.code == selected) { onPick(c) } }
                        }
                        item(key = "h-all") { SectionHeader("All carriers") }
                    }
                    itemsIndexed(filtered, key = { _, c -> c.code }) { i, c ->
                        GroupedItem(index = i, count = filtered.size) { CarrierRow(c, c.code == selected) { onPick(c) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun CarrierRow(carrier: Carrier, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(carrier.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Rounded.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
    }
}

/** A tracking number found on the clipboard, with the copied text it came from. */
private class ClipOffer(val match: TrackingMatch, val text: String)

/**
 * Reads the clipboard for the paste chip. Android shows a "pasted from your clipboard" notice on
 * each read, so it only reads when the clip has changed since the last look (the description and
 * its timestamp can be checked without that notice), and skips clips marked sensitive (passwords).
 */
private class ClipboardWatcher(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(ClipboardManager::class.java)
    private var lastSeen = 0L

    /** A tracking number in a clip not looked at before; null otherwise. Only known formats count. */
    fun newMatch(carriers: List<Carrier>): ClipOffer? {
        val description = manager?.primaryClipDescription ?: return null
        val stamp = description.timestamp
        if (stamp == lastSeen) return null
        lastSeen = stamp
        if (!description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) &&
            !description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        ) return null
        if (Build.VERSION.SDK_INT >= 33 && description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) return null
        val text = runCatching { manager.primaryClip?.getItemAt(0)?.coerceToText(appContext)?.toString() }.getOrNull()
        if (text.isNullOrBlank()) return null
        // A lone code with no known format could be anything (a password, a voucher), so don't offer it.
        return CarrierDetector.extractFromText(text, carriers)
            ?.takeIf { CarrierDetector.guess(it.trackingNumber).isNotEmpty() }
            ?.let { ClipOffer(it, text) }
    }
}
