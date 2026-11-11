package com.ricmakepeace.courier.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.material3.LinearProgressIndicator
import com.ricmakepeace.courier.AiDownloadProgress
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.platform.LocalContext
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.NotificationSettings
import com.ricmakepeace.courier.data.NotifyLevel
import com.ricmakepeace.courier.data.RefreshInterval
import com.ricmakepeace.courier.work.Notifier
import android.annotation.SuppressLint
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

@Composable
fun SettingsScreen(
    hasKey: Boolean,
    notificationsEnabled: Boolean,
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
    aiAvailable: Boolean,
    aiChecking: Boolean,
    aiProblem: String?,
    aiDownloadable: Boolean,
    /** The model download in progress, or null. */
    aiDownload: AiDownloadProgress?,
    onDownloadAi: () -> Unit,
    onToggleAi: (Boolean) -> Unit,
) {
    val uri = LocalUriHandler.current
    // Plain remember, not rememberSaveable: the key must never be written to the saved-state Bundle.
    var keyInput by remember { mutableStateOf("") }
    var showKey by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = { NavBar(title = "Settings", backLabel = "Deliveries", onBack = onBack) },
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
            SectionHeader("Parcel account")
            InsetCard(Modifier.padding(16.dp)) {
                Text(
                    if (hasKey) "Connected. Paste a new key below to replace it."
                    else "Courier needs a Parcel Premium subscription. If you have one, get your API key at " +
                        "web.parcelapp.net → API → Create a Key and paste it here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it.trim() },
                    label = { Text("API key") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                if (showKey) "Hide key" else "Show key",
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
                Button(
                    onClick = { onSaveKey(keyInput); keyInput = "" },
                    enabled = keyInput.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) { Text(if (hasKey) "Replace key" else "Save key") }
            }
            Spacer(Modifier.height(16.dp))
            GroupedItem(index = 0, count = 2) {
                LinkRow("Open web.parcelapp.net") { uri.openUri("https://web.parcelapp.net") }
            }
            GroupedItem(index = 1, count = 2) {
                if (hasKey) LinkRow("Disconnect", destructive = true, onClick = onSignOut)
                else LinkRow("Get Parcel Premium") { uri.openUri(PARCEL_URL) }
            }

            SectionHeader("Notifications")
            GroupedItem(index = 0, count = 1) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Delivery updates", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Get notified when a delivery changes",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = notificationsEnabled, onCheckedChange = onToggleNotifications, enabled = hasKey)
                }
            }

            if (hasKey && notificationsEnabled) {
                NotificationOptions(notificationSettings, onNotificationSettingsChange)
                CheckFrequency(refreshSettings, nextCheckAt, closeWatchCount, onRefreshSettingsChange)
            }

            SectionHeader("On-device AI (Experimental)")
            // Offered only when AICore says the model can be fetched; the app never downloads it unasked.
            val showDownload = aiEnabled && !aiAvailable && (aiDownloadable || aiDownload != null)
            GroupedItem(index = 0, count = if (showDownload) 2 else 1) {
                SwitchRow(
                    title = "Gemini Nano helpers",
                    subtitle = "Reads dispatch emails, explains statuses, places hard-to-find depots",
                    checked = aiEnabled,
                    onCheckedChange = onToggleAi,
                )
            }
            if (showDownload) {
                GroupedItem(index = 1, count = 2) {
                    if (aiDownload == null) {
                        LinkRow("Download Gemini Nano", onClick = onDownloadAi)
                    } else {
                        DownloadProgressRow(aiDownload)
                    }
                }
            }
            SectionFooter(
                when {
                    !aiEnabled -> "Uses Gemini Nano on this phone, if it has it. Nothing is sent anywhere. Off by default."
                    aiChecking -> "Checking whether this phone has Gemini Nano…"
                    aiAvailable -> "Ready. Runs on this phone only; nothing is sent anywhere. Answers may be wrong, so check them."
                    aiDownload != null -> "Android downloads it in the background and keeps it for any app that uses it. You can leave this screen."
                    aiDownloadable -> "Gemini Nano isn't on this phone yet. Download it once, ideally on Wi-Fi; Android keeps it " +
                        "for any app that uses it. Until then Courier works as it does with this off."
                    else -> "Gemini Nano isn't ready on this phone" + (aiProblem?.let { " ($it)" } ?: "") +
                        ", so Courier works as it does with this off. Switch it off and on to check again."
                },
            )

            SectionHeader("Parcel limits")
            GroupedItem(index = 0, count = 2) {
                KeyValueRow("Refreshes this hour", "$readsUsed of ${DeliveryRepository.READ_LIMIT}")
            }
            GroupedItem(index = 1, count = 2) {
                KeyValueRow("Additions left today", "$addsLeft of ${DeliveryRepository.ADD_LIMIT}")
            }
            SectionFooter(
                "Parcel's API allows 20 refreshes an hour and 20 new deliveries a day. " +
                    "The app shows what Parcel's server last fetched from the carrier.",
            )

            SectionHeader("About")
            InsetCard(Modifier.padding(16.dp)) {
                Text(
                    "Courier is an unofficial Android companion for Parcel, built on Parcel's official API. " +
                        "To edit, rename or delete deliveries, use Parcel on your Mac or web.parcelapp.net.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DownloadProgressRow(progress: AiDownloadProgress) {
    val context = LocalContext.current
    val total = progress.totalBytes
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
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
            LinearProgressIndicator(progress = { (progress.bytesDownloaded.toFloat() / total).coerceIn(0f, 1f) }, modifier = bar)
        } else {
            LinearProgressIndicator(modifier = bar)
        }
    }
}

@Composable
private fun LinkRow(text: String, destructive: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

@Composable
private fun CheckFrequency(
    settings: RefreshSettings,
    nextCheckAt: Long,
    closeWatchCount: Int,
    onChange: (RefreshSettings) -> Unit,
) {
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

    SectionHeader("Check for updates")
    val options = RefreshInterval.entries
    options.forEachIndexed { i, option ->
        GroupedItem(index = i, count = options.size) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onChange(settings.copy(interval = option)) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(option.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                if (option == settings.interval) {
                    Icon(Icons.Rounded.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }

    val daily = settings.interval == RefreshInterval.DAILY
    val smartAllowed = settings.interval.allowsSmart
    val extraRows = (if (daily) 1 else 0) + (if (smartAllowed) 1 else 0)
    if (extraRows > 0) {
        Spacer(Modifier.height(16.dp))
        var row = 0
        if (daily) {
            GroupedItem(index = row++, count = extraRows) {
                Row(Modifier.fillMaxWidth().clickable { pickingTime = true }) {
                    KeyValueRow("Time", settings.dailyTime.format(timeFormat))
                }
            }
        }
        if (smartAllowed) {
            GroupedItem(index = row, count = extraRows) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Smart mode", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Every 15 minutes when a delivery is close",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.smart, onCheckedChange = { onChange(settings.copy(smart = it)) })
                }
            }
        }
    }

    val notes = buildList {
        if (settings.smartActive) {
            add(
                "Smart mode switches to every 15 minutes while a delivery is out for delivery or due within " +
                    "${RefreshPlanner.LEAD_HOURS} hours, then goes back to your schedule once it arrives.",
            )
            if (closeWatchCount > 0) {
                add("Watching $closeWatchCount ${if (closeWatchCount == 1) "delivery" else "deliveries"} closely now.")
            }
        }
        if (nextCheckAt > System.currentTimeMillis()) add("Next check around ${whenText(nextCheckAt, timeFormat)}.")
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

private fun whenText(millis: Long, timeFormat: DateTimeFormatter): String {
    val at = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime()
    val time = at.format(timeFormat)
    return when (at.toLocalDate()) {
        LocalDate.now() -> time
        LocalDate.now().plusDays(1) -> "$time tomorrow"
        else -> "$time on ${at.format(DateTimeFormatter.ofPattern("EEE d MMM"))}"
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
        confirmButton = { TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text("Set") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NotificationOptions(s: NotificationSettings, onChange: (NotificationSettings) -> Unit) {
    val context = LocalContext.current
    var pickingQuiet by rememberSaveable { mutableStateOf<String?>(null) } // "start" or "end"
    val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    fun timeOf(minutes: Int) = LocalTime.of(minutes / 60, minutes % 60)

    SectionHeader("Notify me about")
    NotifyLevel.entries.forEachIndexed { i, level ->
        GroupedItem(index = i, count = NotifyLevel.entries.size) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onChange(s.copy(level = level)) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(level.label, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        level.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (level == s.level) Icon(Icons.Rounded.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
    SectionFooter("Out for delivery, delivered and problems also reach your watch. Other updates stay on the phone, silently.")

    // Live card, quiet hours and the times, as one group.
    val liveSupported = Build.VERSION.SDK_INT >= 36
    val rows = buildList {
        if (liveSupported) add("live")
        add("quiet")
        if (s.quietHours) { add("start"); add("end") }
    }
    Spacer(Modifier.height(16.dp))
    rows.forEachIndexed { i, row ->
        GroupedItem(index = i, count = rows.size) {
            when (row) {
                "live" -> {
                    val allowed = Notifier.canShowLiveUpdates(context)
                    SwitchRow(
                        title = "Live card on delivery day",
                        subtitle = if (s.liveUpdates && !allowed) "Turned off in Android settings. Tap to allow."
                        else "Status bar and lock screen while it's out for delivery",
                        checked = s.liveUpdates,
                        onCheckedChange = { onChange(s.copy(liveUpdates = it)) },
                        onClick = if (s.liveUpdates && !allowed) {
                            {
                                // Only reachable on API 36+: the "live" row is added when liveSupported.
                                @SuppressLint("InlinedApi")
                                val promotion = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                val general = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                runCatching { context.startActivity(promotion) }
                                    .onFailure { context.startActivity(general) }
                            }
                        } else null,
                    )
                }
                "quiet" -> SwitchRow(
                    title = "Quiet hours",
                    subtitle = "No background checks or alerts; catches up when they end",
                    checked = s.quietHours,
                    onCheckedChange = { onChange(s.copy(quietHours = it)) },
                )
                else -> {
                    val minutes = if (row == "start") s.quietStart else s.quietEnd
                    Row(Modifier.fillMaxWidth().clickable { pickingQuiet = row }) {
                        KeyValueRow(if (row == "start") "From" else "Until", timeOf(minutes).format(timeFormat))
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    GroupedItem(index = 0, count = 1) {
        LinkRow("Sounds and vibration") {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }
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

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
