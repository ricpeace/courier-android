package com.ricmakepeace.courier.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.ricmakepeace.courier.R
import com.ricmakepeace.courier.data.Carrier
import com.ricmakepeace.courier.data.CarrierDetector
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.ExtractedDelivery
import com.ricmakepeace.courier.data.NewDelivery
import com.ricmakepeace.courier.data.ScanPhase
import com.ricmakepeace.courier.data.TrackingMatch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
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
    /** Where a barcode scan has got to: the button shows progress while it gets ready. */
    scanner: ScanPhase,
    /** Opens the barcode scanner; what it finds arrives through [prefill]. */
    onScan: () -> Unit,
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
                trackingNumber = CarrierDetector.withoutSpaces(tracking),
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
            TopAppBar(
                title = { Text("Add delivery", Modifier.semantics { heading() }) },
                navigationIcon = { CloseButton(onCancel, label = "Cancel") },
                actions = {
                    Button(
                        shapes = ButtonDefaults.shapes(),
                        onClick = ::submit,
                        enabled = canSubmit,
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        if (adding) {
                            CircularProgressIndicator(
                                // The spinner replaces "Add": it names the button meanwhile and is read out.
                                Modifier.size(18.dp).semantics {
                                    contentDescription = "Adding"
                                    liveRegion = LiveRegionMode.Polite
                                },
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text("Add")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp)
                // Phones, even on their side, keep the full width they always had.
                .then(if (LocalTwoPane.current) Modifier.centredMaxWidth(FormMaxWidth) else Modifier),
        ) {
            SectionTitle("Package")
            TonalCard {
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
                ScanButton(scanner, onScan, Modifier.padding(top = 12.dp))
            }

            SectionTitle("Carrier")
            val others = guesses.drop(1).joinToString(", ") { it.name }
            ListRow(
                index = 0,
                count = 1,
                onClick = { picking = true },
                enabled = carriers.isNotEmpty(),
                headline = when {
                    carrier != null -> carrier.name
                    carriers.isEmpty() && !carriersLoaded -> "Loading carriers…"
                    carriers.isEmpty() -> "Couldn't load carriers"
                    else -> "Choose carrier"
                },
                headlineColor = if (carrier != null) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant,
                supporting = when {
                    !detected -> null
                    others.isEmpty() -> "Detected from the tracking number"
                    else -> "Detected from the tracking number · could also be $others"
                },
                leading = { Icon(Icons.Rounded.LocalShipping, null) },
                trailing = if (carriers.isEmpty() && carriersLoaded) {
                    { TextButton(shapes = ButtonDefaults.shapes(), onClick = onRetryCarriers) { Text("Retry") } }
                } else null,
            )

            if (carrier != null && (carrier.showsPostcode || carrier.showsEmail)) {
                SectionTitle("Needed by ${carrier.name}")
                TonalCard {
                    if (carrier.showsPostcode) {
                        OutlinedTextField(
                            value = postcode,
                            onValueChange = { postcode = it },
                            label = { Text(if (carrier.requiresPostcode) "Postcode" else "Postcode (optional)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            // Lets autofill offer the user's own postcode.
                            modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.PostalCode },
                        )
                    }
                    if (carrier.showsEmail) {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text(if (carrier.requiresEmail) "Order email" else "Order email (optional)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (carrier.showsPostcode) 8.dp else 0.dp)
                                .semantics { contentType = ContentType.EmailAddress },
                        )
                    }
                }
            }

            SectionTitle("Options")
            SwitchListRow(
                index = 0,
                count = 1,
                headline = "Confirm on my Apple devices",
                supporting = "Parcel sends a notification to your iPhone/Mac once it's added",
                checked = confirmOnOtherDevices,
                onCheckedChange = { confirmOnOtherDevices = it },
            )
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

/**
 * Opens the barcode scanner: a full-width labelled button under the tracking field, easier to find
 * and to hit than the icon that used to sit inside the field.
 *
 * While the scanner gets ready or downloads, the button shows a spinner and what's happening, with
 * the exact percent. It stays enabled, so the text keeps full contrast and keyboard focus stays on
 * it, but taps are ignored ([ScanPhase.acceptsTap]) and TalkBack hears it as unavailable. TalkBack's
 * text ([ScanPhase.spokenStatus]) changes only between steps and at each quarter of a download, and it's
 * a live region, so it's announced a handful of times instead of at every percent.
 */
@Composable
private fun ScanButton(scanner: ScanPhase, onScan: () -> Unit, modifier: Modifier = Modifier) {
    val progress = (scanner as? ScanPhase.Downloading)?.progress
    val spoken = scanner.spokenStatus
    FilledTonalButton(
        onClick = { if (scanner.acceptsTap) onScan() },
        shapes = ButtonDefaults.shapes(),
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                if (spoken != null) {
                    contentDescription = spoken
                    liveRegion = LiveRegionMode.Polite
                    disabled()
                }
            },
    ) {
        if (scanner.busy) {
            // Hidden from TalkBack: the spinner's progress would be announced on every change.
            val spinner = Modifier.size(18.dp).clearAndSetSemantics {}
            val color = LocalContentColor.current
            if (progress != null) {
                CircularProgressIndicator(progress = { progress }, modifier = spinner, color = color, strokeWidth = 2.dp)
            } else {
                CircularProgressIndicator(spinner, color = color, strokeWidth = 2.dp)
            }
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(
                when {
                    scanner !is ScanPhase.Downloading -> "Getting the barcode scanner ready…"
                    progress == null -> "Downloading the barcode scanner…"
                    else -> "Downloading the barcode scanner… ${(progress * 100).roundToInt()}%"
                },
                // Same-width digits, so the centred label doesn't shift as the percent grows.
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            )
        } else {
            Icon(painterResource(R.drawable.ic_barcode_scanner), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text("Scan barcode")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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
            topBar = {
                TopAppBar(
                    title = { Text("Choose carrier", Modifier.semantics { heading() }) },
                    navigationIcon = { CloseButton(onDismiss, label = "Cancel") },
                )
            },
        ) { padding ->
            val direction = LocalLayoutDirection.current
            Column(
                Modifier
                    .fillMaxSize()
                    // Top and sides from the system bars; the list pads its own end so it scrolls under the nav bar.
                    .padding(
                        top = padding.calculateTopPadding(),
                        start = padding.calculateStartPadding(direction),
                        end = padding.calculateEndPadding(direction),
                    )
                    .imePadding(),
            ) {
                // Styled as a Material search bar: pill-shaped, tonal, no underline.
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search ${carriers.size} carriers") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    // The placeholder goes once something is typed; this name stays.
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .semantics { contentDescription = "Search carriers" },
                )
                val showSuggested = query.isBlank() && suggested.isNotEmpty()
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 16.dp),
                ) {
                    if (showSuggested) {
                        item(key = "h-suggested") { SectionTitle("Suggested for this number") }
                        itemsIndexed(suggested, key = { _, c -> "s-" + c.code }) { i, c ->
                            CarrierRow(c, c.code == selected, i, suggested.size) { onPick(c) }
                        }
                        item(key = "h-all") { SectionTitle("All carriers") }
                    }
                    itemsIndexed(filtered, key = { _, c -> c.code }) { i, c ->
                        CarrierRow(c, c.code == selected, i, filtered.size) { onPick(c) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CarrierRow(carrier: Carrier, selected: Boolean, index: Int, count: Int, onClick: () -> Unit) {
    ListRow(
        index = index,
        count = count,
        headline = carrier.name,
        onClick = onClick,
        trailing = if (selected) {
            { Icon(Icons.Rounded.Check, "Selected", tint = MaterialTheme.colorScheme.primary) }
        } else null,
    )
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
