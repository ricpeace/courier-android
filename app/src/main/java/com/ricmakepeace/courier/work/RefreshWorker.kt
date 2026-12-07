package com.ricmakepeace.courier.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ricmakepeace.courier.data.ApiException
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.MorningSummary
import com.ricmakepeace.courier.data.NotificationRules
import com.ricmakepeace.courier.data.NotificationSettings
import com.ricmakepeace.courier.data.RefreshPlanner
import com.ricmakepeace.courier.widget.CourierWidgets
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Checks Parcel in the background, redraws the widget and notifies on changes. Each run plans
 * the next one (see [RefreshPlanner]), so the gap can change on the fly in smart mode. No checks
 * run in quiet hours: the first one afterwards catches up on anything that changed overnight.
 * Checks run for notifications, for a widget on a home screen, or both (see [checksAreOn]).
 * Always leaves a few of the 20 hourly reads spare so pull-to-refresh keeps working.
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = DeliveryRepository.get(applicationContext)
        val widgetPlaced = CourierWidgets.anyPlaced(applicationContext)
        // Asked again on every run, so a check left queued after the last widget went stops here.
        // A rejected key ends the checks until the app has a working one (see [checksAreOn]): no re-plan here.
        if (!checksAreOn(repo.apiKey != null, repo.notificationsEnabled, widgetPlaced, repo.keyRejected)) return Result.success()
        if (!widgetPlaced && !Notifier.canNotify(applicationContext)) {
            // Fetching now would update the saved copy without telling anyone, so those
            // changes would never be announced. Wait until notifications are allowed again.
            // (With a widget placed the fetch is worth it anyway: the widget shows the changes.)
            if (!isStopped) enqueueNext(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
            return Result.success()
        }
        if (NotificationRules.inQuietHours(LocalTime.now(), quietHoursForChecks(repo.notificationSettings, repo.notificationsEnabled))) {
            // Ran late into quiet hours (e.g. waiting for a network): wait for them to end.
            if (!isStopped) enqueueNext(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
            return Result.success()
        }
        val wasRejected = repo.keyRejected
        try {
            val result = repo.refresh(force = false, reserve = 6, minAgeMs = 10 * 60_000L)
            if (result != null) {
                // First, and on its own: a problem posting notifications mustn't leave the widget stale.
                CourierWidgets.updateAll(applicationContext)
                // Announces nothing while notifications are switched off or blocked by Android.
                Notifier.onRefreshed(applicationContext, result.previous, result.current)
            }
            // From what was just fetched, or the saved list when this run didn't need to fetch. Not
            // after a failed fetch: the next check before noon tries again with fresh data.
            Notifier.postMorningSummaryIfDue(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ApiException && e.keyRejected && repo.keyRejected) {
                // No more checks until the key works: the widget says so, and so does one notice.
                // (A first refusal isn't believed yet: the next planned check asks again.)
                CourierWidgets.updateAll(applicationContext)
                if (isNewRejection(wasRejected, isRejected = true)) Notifier.onKeyRejected(applicationContext)
                return Result.success()
            }
            // Try again at the next planned check; never hammer the API.
        }
        // Queued behind this run, so it starts counting once this one finishes.
        if (!isStopped) enqueueNext(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val NAME = "parcel-check"
        private const val OLD_PERIODIC_NAME = "parcel-refresh" // used by the first version
        private val MIN_GAP: Duration = Duration.ofMinutes(15)

        /** One [sync] at a time: adding and removing widgets can ask twice in quick succession. */
        private val syncing = Mutex()

        /**
         * The app's rule for whether background checks should be scheduled at all: there's someone
         * to tell (notifications) or something to keep fresh (a widget on a home screen). With
         * neither, checking would only spend battery and Parcel's quota. Nor would a key Parcel has
         * refused ([keyRejected]): the app plans checks again once a refresh there succeeds.
         */
        fun checksAreOn(hasApiKey: Boolean, notificationsEnabled: Boolean, widgetPlaced: Boolean, keyRejected: Boolean = false): Boolean =
            hasApiKey && !keyRejected && (notificationsEnabled || widgetPlaced)

        /** Say so once per rejection, not on every check: only when the key wasn't already marked. */
        fun isNewRejection(wasRejected: Boolean, isRejected: Boolean): Boolean = isRejected && !wasRejected

        /**
         * Quiet hours as the checks see them. They're a notification setting, and stay saved while
         * the Notifications switch is off; checks that run only for the widget ignore them.
         */
        fun quietHoursForChecks(settings: NotificationSettings, notificationsEnabled: Boolean): NotificationSettings =
            if (notificationsEnabled || !settings.quietHours) settings else settings.copy(quietHours = false)

        /**
         * The one place that starts or stops the checks: re-plans the next one from the latest data
         * and settings when [checksAreOn], cancels it otherwise. Fetches nothing.
         * @return whether checks are on.
         */
        suspend fun sync(
            context: Context,
            widgetPlaced: Boolean = CourierWidgets.anyPlaced(context),
            repo: DeliveryRepository = DeliveryRepository.get(context),
        ): Boolean = syncing.withLock {
            val on = checksAreOn(repo.apiKey != null, repo.notificationsEnabled, widgetPlaced, repo.keyRejected)
            if (on) enqueueNext(context, ExistingWorkPolicy.REPLACE) else cancel(context)
            on
        }

        private fun cancel(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(NAME)
            wm.cancelUniqueWork(OLD_PERIODIC_NAME)
            DeliveryRepository.get(context).nextCheckAt = 0
        }

        private suspend fun enqueueNext(context: Context, policy: ExistingWorkPolicy) {
            val repo = DeliveryRepository.get(context)
            val zone = ZoneId.systemDefault()
            val now = LocalDateTime.now()
            fun local(millis: Long) = millis.takeIf { it > 0 }?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }
            val last = local(maxOf(repo.lastUpdated, repo.lastAttempt))
            // Never wake inside Parcel's "too many requests" cooldown.
            val cooldown = local(repo.rateLimitedUntil)
            // A check at the morning summary's time, which needs notifications (checks only for the widget don't).
            val morning = MorningSummary.nextAt(now, repo.notificationSettings).takeIf { repo.notificationsEnabled }
            val planned = RefreshPlanner.nextCheckAt(repo.refreshSettings, repo.cachedDeliveries().orEmpty(), last, now, cooldown, morning)
                .coerceAtLeast(now.plus(MIN_GAP))
            val quiet = quietHoursForChecks(repo.notificationSettings, repo.notificationsEnabled)
            val next = NotificationRules.outsideQuietHours(planned, quiet)
            val delay = Duration.between(now, next)

            val request = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setInitialDelay(delay)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(OLD_PERIODIC_NAME)
            wm.enqueueUniqueWork(NAME, policy, request)
            repo.nextCheckAt = System.currentTimeMillis() + delay.toMillis()
        }
    }
}
