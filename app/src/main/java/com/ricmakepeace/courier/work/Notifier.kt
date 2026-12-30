package com.ricmakepeace.courier.work

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.ricmakepeace.courier.MainActivity
import com.ricmakepeace.courier.R
import com.ricmakepeace.courier.data.Alert
import com.ricmakepeace.courier.data.AlertKind
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.MorningSummary
import com.ricmakepeace.courier.data.NotificationRules
import com.ricmakepeace.courier.data.ScanZones
import com.ricmakepeace.courier.data.NextSteps
import com.ricmakepeace.courier.data.TrackingLinks
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Posts delivery notifications:
 * - alerts on changes, filtered by the user's "Notify me about" choice, on three channels so
 *   sounds can be tuned per type; only key moments and problems are sent to the watch;
 * - a Live Update (status-bar chip, lock screen, journey bar) while a parcel is out for delivery;
 * - a summary when several alerts are showing; silent alerts during quiet hours;
 * - each morning, a silent list of the parcels due that day ([MorningSummary]).
 */
object Notifier {
    private const val CH_KEY = "key_moments"
    private const val CH_PROBLEMS = "problems"
    private const val CH_OTHER = "other_updates"
    private const val CH_LIVE = "live_delivery"
    private const val CH_CONNECTION = "parcel_connection"
    private const val OLD_CHANNEL = "delivery_updates" // first version
    private const val CH_DUE = "due_today"
    /** Its own tag and no group: it isn't a change, so it stays out of the alerts' summary. */
    private const val TAG_DUE = "due_today"

    private const val GROUP = "deliveries"
    private const val TAG_ALERT = "alert"
    private const val TAG_LIVE = "live"
    private const val TAG_SUMMARY = "summary"
    private const val TAG_CONNECTION = "connection"
    private const val EXTRA_ID = "courier.delivery_id"
    private const val BRAND = 0xFF2F6BFF.toInt()
    private const val ALERT_TIMEOUT_WITH_LIVE_MS = 30 * 60_000L

    /** False when Android won't show our notifications (permission refused, or blocked in Settings). */
    fun canNotify(context: Context): Boolean {
        val permitted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return permitted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Live Updates exist from Android 16, and the user can switch them off for the app. */
    fun canShowLiveUpdates(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 36 && NotificationManagerCompat.from(context).canPostPromotedNotifications()

    /**
     * This device has Live Updates at all. Some Android 16.0 devices (e.g. a Lenovo tablet) have the
     * API but no Live Updates in the system: the app may not post them and there's no setting to
     * allow it. So: allowed now, or Android has the page where the user can allow them.
     */
    fun liveUpdatesSupported(context: Context): Boolean =
        canShowLiveUpdates(context) ||
            (Build.VERSION.SDK_INT >= 36 && liveUpdatesSettings(context).resolveActivity(context.packageManager) != null)

    /** Android's page for allowing this app's Live Updates (API 36+; see [liveUpdatesSupported]). */
    @SuppressLint("InlinedApi")
    fun liveUpdatesSettings(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    private fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel(OLD_CHANNEL)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_KEY, "Out for delivery & delivered", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "Out for delivery, delivered and ready for pickup. Also sent to your watch." },
                NotificationChannel(CH_PROBLEMS, "Problems", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "Failed delivery attempts and parcels that need attention. Also sent to your watch." },
                NotificationChannel(CH_OTHER, "Other updates", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Shipping progress, scans and new delivery dates. Silent, phone only." },
                NotificationChannel(CH_LIVE, "Live delivery", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "The live card while a parcel is out for delivery." },
                NotificationChannel(CH_CONNECTION, "Connection to Parcel", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "When Parcel stops accepting your API key. Phone only." },
                NotificationChannel(CH_DUE, "Due today", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Each morning, the parcels expected that day. Silent, phone only." },
            ),
        )
    }

    /**
     * Tells the user Parcel refused the API key, if notifications are on and allowed. Called once
     * per rejection (see [RefreshWorker.isNewRejection]); [cancelKeyRejected] removes it again.
     */
    fun onKeyRejected(context: Context) {
        if (!DeliveryRepository.get(context).notificationsEnabled || !canNotify(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CH_CONNECTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(BRAND)
            .setContentTitle("Courier can't check your deliveries")
            .setContentText("Parcel didn't accept the API key. Open Courier to check it.")
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setContentIntent(openIntent(context, null))
            .setAutoCancel(true)
            .setLocalOnly(true)
            .build()
        NotificationManagerCompat.from(context).safeNotify(context, 0, TAG_CONNECTION, notification)
    }

    /** The key works again (or was replaced, or removed): the notice no longer applies. */
    fun cancelKeyRejected(context: Context) = NotificationManagerCompat.from(context).cancel(TAG_CONNECTION, 0)

    /** After a background check: alert on what changed, then bring the live cards up to date. */
    suspend fun onRefreshed(context: Context, previous: List<Delivery>?, current: List<Delivery>) =
        withContext(Dispatchers.Default) {
            val repo = DeliveryRepository.get(context)
            if (!repo.notificationsEnabled || !canNotify(context)) return@withContext
            ensureChannels(context)
            val live = syncLiveUpdatesNow(context, current)
            if (previous == null) return@withContext

            val settings = repo.notificationSettings
            val quiet = NotificationRules.inQuietHours(LocalTime.now(), settings)
            val carriers = repo.cachedCarrierNames()
            for (alert in NotificationRules.alerts(previous, current, settings.level, repo.mutedDeliveries)) {
                val hasLive = alert.delivery.id in live
                if (hasLive && NotificationRules.liveCardCovers(alert)) continue // the live card already shows it
                postAlert(context, alert, carriers[alert.delivery.carrierCode], quiet, hasLive)
            }
            updateSummary(context)
        }

    /** Show, update or remove live cards to match [current]. Safe to call after any refresh. */
    suspend fun syncLiveUpdates(context: Context, current: List<Delivery>) = withContext(Dispatchers.Default) {
        if (canNotify(context)) {
            ensureChannels(context)
            syncLiveUpdatesNow(context, current)
        }
    }

    /** @return ids of deliveries that now have a live card. */
    private fun syncLiveUpdatesNow(context: Context, current: List<Delivery>): Set<String> {
        val repo = DeliveryRepository.get(context)
        val wanted = if (repo.notificationsEnabled && repo.notificationSettings.liveUpdates && canShowLiveUpdates(context)) {
            val skip = repo.mutedDeliveries + repo.liveDismissed
            current.filter { NotificationRules.wantsLiveUpdate(it) && it.id !in skip }
        } else emptyList()
        val wantedIds = wanted.map { it.id }.toSet()

        val nm = context.getSystemService(NotificationManager::class.java)
        nm.activeNotifications
            .filter { it.tag == TAG_LIVE && it.notification.extras.getString(EXTRA_ID) !in wantedIds }
            .forEach { nm.cancel(TAG_LIVE, it.id) }

        val carriers = if (wanted.isEmpty()) emptyMap() else repo.cachedCarrierNames()
        val now = LocalDateTime.now()
        wanted.forEach { postLive(context, it, carriers[it.carrierCode], now) }
        // Move the van along between checks while a card's bar is still creeping towards its time.
        val soon = now.plusMinutes(LiveCardTickReceiver.TICK_MINUTES)
        LiveCardTickReceiver.plan(context, due = wanted.any { NotificationRules.liveBar(it, now) != NotificationRules.liveBar(it, soon) })
        return wantedIds
    }

    private fun postAlert(context: Context, alert: Alert, carrierName: String?, quiet: Boolean, hasLive: Boolean) {
        val d = alert.delivery
        val status = NextSteps.shownStatus(d)
        val is24 = DateFormat.is24HourFormat(context)
        val today = LocalDate.now()
        val channel = when (alert.kind) {
            AlertKind.KEY -> CH_KEY
            AlertKind.PROBLEM -> CH_PROBLEMS
            AlertKind.MINOR -> CH_OTHER
        }
        // Short first line for the watch and the collapsed view; the scan and estimate when expanded.
        val text = NotificationRules.alertText(alert, today, is24)
        // A moved date isn't a scan: it happened about now, and it's the news, not a buzz to tidy away.
        val dateMoved = alert.dateMovedFrom != null
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(StatusIcons.forStatus(status))
            .setColor(status.colorArgb)
            .setContentTitle(d.description)
            .setContentText(text.line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.expanded))
            .setSubText(carrierName)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openIntent(context, d))
            .setAutoCancel(true)
            .setGroup(GROUP)
            .setLocalOnly(alert.kind == AlertKind.MINOR) // only key moments and problems reach the watch
            .setSilent(quiet)
            .addExtras(idExtras(d))
        // A missed delivery: the carrier's page, where it can be rearranged (NextSteps), before Mute.
        NextSteps.notificationAction(d, hasLink = TrackingLinks.url(d.carrierCode, d.trackingNumber) != null)?.let { label ->
            trackingPageIntent(context, d)?.let { builder.addAction(0, label, it) }
        }
        builder.addAction(0, "Mute this delivery", actionIntent(context, NotificationActionReceiver.ACTION_MUTE, d))
        if (!dateMoved) eventMillis(d)?.let { builder.setWhen(it).setShowWhen(true) }
        // The live card stays up; the alert is just the buzz, so let it tidy itself away.
        if (hasLive && !dateMoved) builder.setTimeoutAfter(ALERT_TIMEOUT_WITH_LIVE_MS)
        NotificationManagerCompat.from(context).safeNotify(context, d.id.hashCode(), TAG_ALERT, builder.build())
    }

    private fun postLive(context: Context, d: Delivery, carrierName: String?, now: LocalDateTime) {
        val is24 = DateFormat.is24HourFormat(context)
        val today = now.toLocalDate()
        // No "Expected 11:23–12:23" in front of the update that says just that.
        val time = NotificationRules.timeToday(d, today)
        val window = time?.takeIf { !it.inLatestUpdate }?.label(is24)
        val text = listOfNotNull(
            window?.let { "Expected $it" },
            d.latestEvent?.text?.takeIf { it.isNotBlank() && it != d.status.label },
        ).joinToString(" · ").ifBlank { d.status.label }

        val faded = (d.status.colorArgb and 0x00FFFFFF) or 0x66000000
        // With a time today the van creeps towards the end as it nears, past a dot where the window opens.
        val bar = NotificationRules.liveBar(d, now)
        val points = NotificationRules.JOURNEY_POINTS.map { NotificationCompat.ProgressStyle.Point(it).setColor(faded) } +
            listOfNotNull(bar.windowOpens?.let { NotificationCompat.ProgressStyle.Point(it).setColor(d.status.colorArgb) })
        val style = NotificationCompat.ProgressStyle()
            .setStyledByProgress(true)
            .setProgressSegments(
                List(3) { NotificationCompat.ProgressStyle.Segment(NotificationRules.JOURNEY_MAX / 3).setColor(BRAND) },
            )
            .setProgressPoints(points)
            .setProgress(bar.progress)
            .setProgressTrackerIcon(StatusIcons.tracker(BRAND))

        val notification = NotificationCompat.Builder(context, CH_LIVE)
            .setSmallIcon(StatusIcons.forStatus(d.status))
            .setColor(d.status.colorArgb)
            .setContentTitle(d.description)
            .setContentText(text)
            .setSubText(carrierName ?: d.status.label)
            .setStyle(style)
            .setOngoing(true)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(NotificationRules.chipText(time, is24))
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openIntent(context, d))
            .setDeleteIntent(actionIntent(context, NotificationActionReceiver.ACTION_LIVE_DISMISSED, d))
            .apply {
                // First, as the action people want on the day: the carrier's own page or app, where
                // many show the driver's position, stops to go or a delivery window that Parcel doesn't.
                trackingPageIntent(context, d)?.let { addAction(0, "Track live", it) }
            }
            .addAction(0, "Stop live updates", actionIntent(context, NotificationActionReceiver.ACTION_STOP_LIVE, d))
            .addExtras(idExtras(d))
            .build()
        NotificationManagerCompat.from(context).safeNotify(context, d.id.hashCode(), TAG_LIVE, notification)
    }

    /** One tidy "3 delivery updates" entry instead of a loose stack (and one buzz on the watch). */
    private fun updateSummary(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val alerts = nm.activeNotifications.filter { it.tag == TAG_ALERT }
        if (alerts.size < 2) {
            nm.cancel(TAG_SUMMARY, 0)
            return
        }
        val inbox = NotificationCompat.InboxStyle()
        alerts.forEach { sbn ->
            val e = sbn.notification.extras
            inbox.addLine("${e.getCharSequence(NotificationCompat.EXTRA_TITLE)}: ${e.getCharSequence(NotificationCompat.EXTRA_TEXT)}")
        }
        val summary = NotificationCompat.Builder(context, CH_OTHER)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(BRAND)
            .setContentTitle("${alerts.size} delivery updates")
            .setStyle(inbox)
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setContentIntent(openIntent(context, null))
            .build()
        NotificationManagerCompat.from(context).safeNotify(context, 0, TAG_SUMMARY, summary)
    }

    /**
     * After a background check: the morning's "due today" summary, when [MorningSummary.isDue]. The
     * day counts as done even when nothing is due, so a parcel going out at 10:00 gets its own alert
     * rather than a late summary.
     */
    suspend fun postMorningSummaryIfDue(context: Context) = withContext(Dispatchers.Default) {
        val repo = DeliveryRepository.get(context)
        val now = LocalDateTime.now()
        if (!MorningSummary.isDue(now, repo.notificationSettings, repo.morningSummaryDay)) return@withContext
        // Not marked as done while blocked: allowing notifications later this morning still brings it.
        if (!repo.notificationsEnabled || !canNotify(context)) return@withContext
        repo.morningSummaryDay = now.toLocalDate()
        postMorningSummary(context, repo.cachedDeliveries().orEmpty(), repo.mutedDeliveries)
    }

    /** Posts the "due today" summary for [deliveries] now, whatever the time; nothing when nothing's due. */
    fun postMorningSummary(context: Context, deliveries: List<Delivery>, muted: Set<String>) {
        if (!canNotify(context)) return
        ensureChannels(context)
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val due = MorningSummary.dueToday(deliveries, muted, today)
        val text = MorningSummary.text(due, today, DateFormat.is24HourFormat(context)) ?: return
        val only = due.singleOrNull()
        val builder = NotificationCompat.Builder(context, CH_DUE)
            .setColor(only?.status?.colorArgb ?: BRAND)
            .setContentTitle(text.title)
            .setContentText(text.line)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            // The delivery when there's one, the list when there are several.
            .setContentIntent(openIntent(context, only))
            .setAutoCancel(true)
            .setLocalOnly(true) // only key moments and problems reach the watch
            .setSilent(true)
            // About today only: gone at midnight if it's still there.
            .setTimeoutAfter(Duration.between(now, today.plusDays(1).atStartOfDay()).toMillis())
        if (only != null) builder.setSmallIcon(StatusIcons.forStatus(only.status)) else builder.setSmallIcon(R.drawable.ic_notification)
        if (text.lines.isNotEmpty()) {
            builder.setStyle(NotificationCompat.InboxStyle().also { inbox -> text.lines.forEach { inbox.addLine(it) } })
        }
        NotificationManagerCompat.from(context).safeNotify(context, 0, TAG_DUE, builder.build())
    }

    /** Lets [syncLiveUpdatesNow] find each live card's delivery. */
    private fun idExtras(d: Delivery) = Bundle().apply { putString(EXTRA_ID, d.id) }

    /**
     * The one place notifications are posted. Callers check [canNotify] first, but the permission
     * can be revoked mid-run, so check again here and never let a SecurityException crash the app.
     */
    private fun NotificationManagerCompat.safeNotify(context: Context, id: Int, tag: String? = null, notification: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            notify(tag, id, notification)
        } catch (_: SecurityException) {
            // Permission withdrawn between the check and the post: drop this one.
        }
    }

    /** Remove everything about one delivery (after muting it). */
    fun cancelFor(context: Context, id: String) {
        val nm = NotificationManagerCompat.from(context)
        nm.cancel(TAG_ALERT, id.hashCode())
        nm.cancel(TAG_LIVE, id.hashCode())
        updateSummary(context)
    }

    fun cancelLive(context: Context, id: String) = NotificationManagerCompat.from(context).cancel(TAG_LIVE, id.hashCode())

    fun cancelAll(context: Context) = NotificationManagerCompat.from(context).cancelAll()

    /** Opens the app at [d]'s detail screen, or just opens it when [d] is null (the summary). */
    private fun openIntent(context: Context, d: Delivery?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
        if (d != null) {
            intent.putExtra(MainActivity.EXTRA_DELIVERY_ID, d.id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context, d?.id?.hashCode() ?: 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /**
     * Opens the carrier's tracking page for [d] (see [TrackingLinks]): the browser, or the carrier's
     * own app if it handles the link. Null for a carrier without a known page.
     */
    private fun trackingPageIntent(context: Context, d: Delivery): PendingIntent? {
        val url = TrackingLinks.url(d.carrierCode, d.trackingNumber) ?: return null
        val intent = Intent(Intent.ACTION_VIEW, url.toUri())
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            context, ("track" + d.id).hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun actionIntent(context: Context, action: String, d: Delivery): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction(action)
            .putExtra(NotificationActionReceiver.EXTRA_ID, d.id)
        return PendingIntent.getBroadcast(
            context, (action + d.id).hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** When the latest scan happened, so the notification shows the carrier's time, not ours. */
    private fun eventMillis(d: Delivery): Long? = ScanZones.latestScanInstant(d)?.toEpochMilli()
}
