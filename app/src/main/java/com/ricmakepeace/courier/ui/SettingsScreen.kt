package com.ricmakepeace.courier.ui

import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Button
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.material3.LinearWavyProgressIndicator
import com.ricmakepeace.courier.BuildConfig
import com.ricmakepeace.courier.AiDownloadProgress
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.platform.LocalContext
import com.ricmakepeace.courier.data.Dates
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.GitHubReleases
import com.ricmakepeace.courier.data.MorningSummary
import com.ricmakepeace.courier.data.NotificationSettings
import com.ricmakepeace.courier.data.NotifyLevel
import com.ricmakepeace.courier.data.RefreshInterval
import com.ricmakepeace.courier.work.Notifier
import com.ricmakepeace.courier.work.RefreshWorker
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.ricmakepeace.courier.data.RefreshPlanner
import com.ricmakepeace.courier.data.RefreshSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    hasKey: Boolean,
    /** Parcel has refused the saved key: the account card says so, and that checks have stopped. */
    keyRejected: Boolean,
    notificationsEnabled: Boolean,
    /** A Courier widget is on a home screen: checks run for it even with notifications off. */
    widgetPlaced: Boolean,
    refreshSettings: RefreshSettings,
    notificationSettings: NotificationSettings,
    onNotificationSettingsChange: (NotificationSettings) -> Unit,
    nextCheckAt: Long,
    /** Deliveries smart mode is currently checking every 15 minutes. */
    closeWatchCount: Int,
    readsUsed: Int,
    addsLeft: Int,
    onBack: () -> Unit,
    onSaveKey: (String) -> Unit,
    onSignOut: () -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onRefreshSettingsChange: (RefreshSettings) -> Unit,
    aiEnabled: Boolean,
    /** Whether this device can run Gemini Nano at all; null while unknown (the switch stays usable). */
    aiSupported: Boolean?,
    aiAvailable: Boolean,
    aiChecking: Boolean,
    aiProblem: String?,
    aiDownloadable: Boolean,
    /** The model download in progress, or null. */
    aiDownload: AiDownloadProgress?,
    onDownloadAi: () -> Unit,
    onToggleAi: (Boolean) -> Unit,
    /** A newer version on GitHub, or null. */
    updateAvailable: String?,
) {
    val uri = LocalUriHandler.current
    // Plain remember, not rememberTextFieldState (which is saveable): the key must never be written to the saved-state Bundle.
    val keyInput = remember { TextFieldState() }
    var showKey by rememberSaveable { mutableStateOf(false) }

    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("Settings", Modifier.semantics { heading() }) },
                navigationIcon = { BackButton(onBack) },
                scrollBehavior = scroll,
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
            SectionTitle("Parcel account")
            TonalCard {
                if (hasKey && keyRejected) {
                    Text(
                        "Parcel rejected this API key, so background checks have stopped.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Text(
                    if (hasKey && keyRejected) "Check your Parcel Premium subscription, or create a new key at " +
                        "web.parcelapp.net → API and paste it below."
                    else if (hasKey) "Connected. Paste a new key below to replace it."
                    else "Courier needs a Parcel Premium subscription. If you have one, get your API key at " +
                        "web.parcelapp.net → API → Create a Key and paste it here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedSecureTextField(
                    state = keyInput,
                    label = { Text("API key") },
                    textObfuscationMode = if (showKey) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    trailingIcon = {
                        IconButton(shapes = IconButtonDefaults.shapes(), onClick = { showKey = !showKey }) {
                            Icon(
                                if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                if (showKey) "Hide key" else "Show key",
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
                Button(
                    shapes = ButtonDefaults.shapes(),
                    onClick = { onSaveKey(keyInput.text.toString().trim()); keyInput.clearText() },
                    enabled = keyInput.text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) { Text(if (hasKey) "Replace key" else "Save key") }
            }
            Spacer(Modifier.height(16.dp))
            LinkRow("Open web.parcelapp.net", index = 0, count = 2, external = true) { uri.openUri("https://web.parcelapp.net") }
            if (hasKey) LinkRow("Disconnect", index = 1, count = 2, destructive = true, onClick = onSignOut)
            else LinkRow("Get Parcel Premium", index = 1, count = 2, external = true) { uri.openUri(PARCEL_URL) }

            SectionTitle("Notifications")
            SwitchListRow(
                index = 0,
                count = 1,
                headline = "Delivery updates",
                supporting = "Get notified when a delivery changes",
                checked = notificationsEnabled,
                onCheckedChange = onToggleNotifications,
                enabled = hasKey,
            )

            if (hasKey && notificationsEnabled) NotificationOptions(notificationSettings, onNotificationSettingsChange)
            if (RefreshWorker.checksAreOn(hasKey, notificationsEnabled, widgetPlaced)) {
                CheckFrequency(refreshSettings, nextCheckAt, closeWatchCount, forWidgetOnly = !notificationsEnabled, onRefreshSettingsChange)
            }

            SectionTitle("On-device AI (Experimental)")
            // Offered only when AICore says the model can be fetched; the app never downloads it unasked.
            // A device that can never run it gets a greyed-out switch that says so, not one that fails later.
            val unsupported = aiSupported == false
            val showDownload = !unsupported && aiEnabled && !aiAvailable && (aiDownloadable || aiDownload != null)
            SwitchListRow(
                index = 0,
                count = if (showDownload) 2 else 1,
                headline = "Gemini Nano AI support",
                supporting = if (unsupported) "Not supported on this device"
                else "Reads dispatch emails, shortens long names and updates, places hard-to-find depots",
                checked = aiEnabled && !unsupported,
                onCheckedChange = onToggleAi,
                enabled = !unsupported,
            )
            if (showDownload) {
                if (aiDownload == null) {
                    LinkRow("Download Gemini Nano", index = 1, count = 2, icon = Icons.Rounded.Download, onClick = onDownloadAi)
                } else {
                    GroupCard(index = 1, count = 2) { DownloadProgressRow(aiDownload) }
                }
            }
            SectionFooter(
                when {
                    unsupported -> "Gemini Nano AI runs only on some newer phones and tablets. Courier works fully without it."
                    !aiEnabled -> "Uses Gemini Nano AI on this device, if it has it. Nothing is sent anywhere. Off by default."
                    aiChecking -> "Checking whether this device has Gemini Nano…"
                    aiAvailable -> "Ready. Runs on this device only; nothing is sent anywhere. Answers may be wrong, so check them."
                    aiDownload != null -> "Android downloads it in the background and keeps it for any app that uses it. You can leave this screen."
                    aiDownloadable -> "Gemini Nano isn't on this device yet. Download it once, ideally on Wi-Fi; Android keeps it " +
                        "for any app that uses it. Until then Courier works as it does with this off."
                    else -> "Gemini Nano isn't ready on this device" + (aiProblem?.let { " ($it)" } ?: "") +
                        ", so Courier works as it does with this off. Switch it off and on to check again."
                },
            )

            SectionTitle("Parcel limits")
            ValueListRow("Refreshes this hour", "$readsUsed of ${DeliveryRepository.READ_LIMIT}", index = 0, count = 2)
            ValueListRow("Additions left today", "$addsLeft of ${DeliveryRepository.ADD_LIMIT}", index = 1, count = 2)
            SectionFooter(
                "Parcel's API allows 20 refreshes an hour and 20 new deliveries a day. " +
                    "The app shows what Parcel's server last fetched from the carrier.",
            )

            SectionTitle("About")
            TonalCard {
                Text(
                    "Courier is an unofficial Android companion for Parcel, built on Parcel's official API. " +
                        "To edit, rename or delete deliveries, use Parcel on your Mac or web.parcelapp.net.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                updateAvailable?.let {
                    Button(shapes = ButtonDefaults.shapes(), onClick = { uri.openUri(GitHubReleases.PAGE) }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                        Text("Get Courier $it")
                    }
                }
            }
            // Which build a device has: the commit it was built from ("+": with changes since) and its day.
            SectionFooter("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.COMMIT}), ${BuildConfig.COMMIT_DAY}")
        }
    }
}

@Composable
private fun DownloadProgressRow(progress: AiDownloadProgress) {
    val context = LocalContext.current
    val total = progress.totalBytes
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
        Text(
            if (total > 0) {
                "Downloading… ${Formatter.formatShortFileSize(context, progress.bytesDownloaded)} of " +
                    Formatter.formatShortFileSize(context, total)
            } else {
                "Downloading…"
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        val bar = Modifier.fillMaxWidth().padding(top = 10.dp)
        if (total > 0) {
            LinearWavyProgressIndicator(progress = { (progress.bytesDownloaded.toFloat() / total).coerceIn(0f, 1f) }, modifier = bar)
        } else {
            LinearWavyProgressIndicator(modifier = bar)
        }
    }
}

/** A tappable row that opens something or acts: external links get the "opens elsewhere" icon. */
@Composable
private fun LinkRow(
    text: String,
    index: Int,
    count: Int,
    destructive: Boolean = false,
    external: Boolean = false,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    ListRow(
        index = index,
        count = count,
        headline = text,
        onClick = onClick,
        headlineColor = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified,
        leading = icon?.let { { Icon(it, null) } },
        trailing = if (external) {
            // Says what the icon shows: this leaves Courier (a browser, or Android's settings).
            { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Opens in another app", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else null,
    )
}

/** One option of a single-choice list, with a radio button. */
@Composable
private fun ChoiceRow(label: String, detail: String?, selected: Boolean, index: Int, count: Int, onClick: () -> Unit) {
    ListRow(
        index = index,
        count = count,
        headline = label,
        supporting = detail,
        leading = { RadioButton(selected = selected, onClick = null) },
        selected = selected,
        onClick = onClick,
    )
}

@Composable
private fun CheckFrequency(
    settings: RefreshSettings,
    nextCheckAt: Long,
    closeWatchCount: Int,
    /** Notifications are off, so the footer says why checks still run. */
    forWidgetOnly: Boolean,
    onChange: (RefreshSettings) -> Unit,
) {
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

    SectionTitle("Check for updates")
    val options = RefreshInterval.entries
    options.forEachIndexed { i, option ->
        ChoiceRow(option.label, null, option == settings.interval, i, options.size) {
            onChange(settings.copy(interval = option))
        }
    }

    val daily = settings.interval == RefreshInterval.DAILY
    val smartAllowed = settings.interval.allowsSmart
    val extraRows = (if (daily) 1 else 0) + (if (smartAllowed) 1 else 0)
    if (extraRows > 0) {
        Spacer(Modifier.height(16.dp))
        var row = 0
        if (daily) {
            ValueListRow("Time", settings.dailyTime.format(timeFormat), index = row++, count = extraRows, onClick = { pickingTime = true })
        }
        if (smartAllowed) {
            SwitchListRow(
                index = row,
                count = extraRows,
                headline = "Smart mode",
                supporting = "Every 15 minutes when a delivery is close",
                checked = settings.smart,
                onCheckedChange = { onChange(settings.copy(smart = it)) },
            )
        }
    }

    val notes = buildList {
        if (forWidgetOnly) add("Checking so the widget stays up to date.")
        if (settings.smartActive) {
            add(
                "Smart mode switches to every 15 minutes while a delivery is out for delivery or due within " +
                    "${RefreshPlanner.LEAD_HOURS} hours, then goes back to your schedule once it arrives.",
            )
            if (closeWatchCount > 0) {
                add("Watching $closeWatchCount ${if (closeWatchCount == 1) "delivery" else "deliveries"} closely now.")
            }
        }
        if (nextCheckAt > System.currentTimeMillis()) {
            val at = Instant.ofEpochMilli(nextCheckAt).atZone(ZoneId.systemDefault()).toLocalDateTime()
            add("Next check around ${Dates.comingMoment(at, LocalDate.now())}.")
        }
        add("Android may delay checks a little to save battery.")
    }
    SectionFooter(notes.joinToString(" "))

    if (pickingTime) {
        TimeDialog(
            title = "Daily check time",
            initial = settings.dailyTime,
            onDismiss = { pickingTime = false },
            onConfirm = { minuteOfDay ->
                pickingTime = false
                onChange(settings.copy(dailyMinuteOfDay = minuteOfDay))
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, initial: LocalTime, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = DateFormat.is24HourFormat(context),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = state) },
        confirmButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text("Set") } },
        dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NotificationOptions(s: NotificationSettings, onChange: (NotificationSettings) -> Unit) {
    val context = LocalContext.current
    var pickingQuiet by rememberSaveable { mutableStateOf<String?>(null) } // "start" or "end"
    val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    fun timeOf(minutes: Int) = LocalTime.of(minutes / 60, minutes % 60)

    SectionTitle("Notify me about")
    NotifyLevel.entries.forEachIndexed { i, level ->
        ChoiceRow(level.label, level.detail, level == s.level, i, NotifyLevel.entries.size) {
            onChange(s.copy(level = level))
        }
    }
    SectionFooter("Out for delivery, delivered and problems also reach your watch. Other updates stay on the phone, silently.")

    // Live card, quiet hours and the times, as one group.
    val liveSupported = Build.VERSION.SDK_INT >= 36
    val rows = buildList {
        if (liveSupported) add("live")
        add("quiet")
        if (s.quietHours) { add("start"); add("end") }
        add("summary")
    }
    Spacer(Modifier.height(16.dp))
    rows.forEachIndexed { i, row ->
        when (row) {
            "live" -> {
                val allowed = Notifier.canShowLiveUpdates(context)
                // Some Android 16.0 devices have no Live Updates at all: greyed out and saying so,
                // rather than a switch that can never work.
                val available = remember { Notifier.liveUpdatesSupported(context) }
                val fix = available && s.liveUpdates && !allowed
                // When Android has blocked it, the whole row opens the setting that allows it.
                SwitchListRow(
                    index = i,
                    count = rows.size,
                    headline = "Live card on delivery day",
                    supporting = when {
                        !available -> "Not available on this device's version of Android"
                        fix -> "Turned off in Android settings. Tap to allow."
                        else -> "Status bar and lock screen while it's out for delivery"
                    },
                    checked = s.liveUpdates && available,
                    onCheckedChange = { onChange(s.copy(liveUpdates = it)) },
                    enabled = available,
                    onClick = if (fix) {
                        { runCatching { context.startActivity(Notifier.liveUpdatesSettings(context)) } }
                    } else null,
                )
            }
            "quiet" -> {
                SwitchListRow(
                    index = i,
                    count = rows.size,
                    headline = "Quiet hours",
                    supporting = "No background checks or alerts; catches up when they end",
                    checked = s.quietHours,
                    onCheckedChange = { onChange(s.copy(quietHours = it)) },
                )
            }
            "summary" -> {
                SwitchListRow(
                    index = i,
                    count = rows.size,
                    headline = "Morning summary",
                    // Its time follows quiet hours, so it sits with them and says which time applies.
                    supporting = MorningSummary.settingText(s, DateFormat.is24HourFormat(context)),
                    checked = s.morningSummary,
                    onCheckedChange = { onChange(s.copy(morningSummary = it)) },
                )
            }
            else -> {
                val minutes = if (row == "start") s.quietStart else s.quietEnd
                ValueListRow(
                    if (row == "start") "From" else "Until", timeOf(minutes).format(timeFormat),
                    index = i,
                    count = rows.size,
                    onClick = { pickingQuiet = row },
                )
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    LinkRow("Sounds and vibration", index = 0, count = 1, external = true) {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }
    SectionFooter("Choose a different sound for each type, such as out for delivery or problems, in Android's settings.")

    pickingQuiet?.let { which ->
        TimeDialog(
            title = if (which == "start") "Quiet from" else "Quiet until",
            initial = timeOf(if (which == "start") s.quietStart else s.quietEnd),
            onDismiss = { pickingQuiet = null },
            onConfirm = { minute ->
                pickingQuiet = null
                onChange(if (which == "start") s.copy(quietStart = minute) else s.copy(quietEnd = minute))
            },
        )
    }
}
