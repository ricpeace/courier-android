package com.ricmakepeace.courier.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ricmakepeace.courier.data.DeliveryRepository
import com.ricmakepeace.courier.data.NotificationRules
import com.ricmakepeace.courier.data.RefreshPlanner
import com.ricmakepeace.courier.widget.CourierWidgets
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException

/**
 * Checks Parcel in the background and notifies on changes. Each run plans the next one
 * (see [RefreshPlanner]), so the gap can change on the fly in smart mode. No checks run in
 * quiet hours: the first one afterwards catches up on anything that changed overnight.
 * Always leaves a few of the 20 hourly reads spare so pull-to-refresh keeps working.
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = DeliveryRepository.get(applicationContext)
        if (repo.apiKey == null || !repo.notificationsEnabled) return Result.success()
        if (!Notifier.canNotify(applicationContext)) {
            // Fetching now would update the saved copy without telling anyone, so those
            // changes would never be announced. Wait until notifications are allowed again.
            if (!isStopped) enqueueNext(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
            return Result.success()
        }
        if (NotificationRules.inQuietHours(LocalTime.now(), repo.notificationSettings)) {
            // Ran late into quiet hours (e.g. waiting for a network): wait for them to end.
            if (!isStopped) enqueueNext(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
            return Result.success()
        }
        try {
            val result = repo.refresh(force = false, reserve = 6, minAgeMs = 10 * 60_000L)
            if (result != null) {
                // First, and on its own: a problem posting notifications mustn't leave the widget stale.
                CourierWidgets.updateAll(applicationContext)
                Notifier.onRefreshed(applicationContext, result.previous, result.current)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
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

        /** The app's rule for whether background checks should be scheduled at all. */
        fun checksAreOn(hasApiKey: Boolean, notificationsEnabled: Boolean): Boolean = hasApiKey && notificationsEnabled

        /** Re-plan the next check from the latest data and settings. */
        suspend fun schedule(context: Context) = enqueueNext(context, ExistingWorkPolicy.REPLACE)

        fun cancel(context: Context) {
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
            val planned = RefreshPlanner.nextCheckAt(repo.refreshSettings, repo.cachedDeliveries().orEmpty(), last, now, cooldown)
                .coerceAtLeast(now.plus(MIN_GAP))
            val next = NotificationRules.outsideQuietHours(planned, repo.notificationSettings)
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
