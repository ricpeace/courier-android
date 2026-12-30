package com.ricmakepeace.courier.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** A saved copy of Parcel's list; null when the file is missing or unreadable. Call off the main thread. */
internal fun readDeliveriesFile(file: File): List<Delivery>? =
    if (!file.exists()) null else runCatching { parseDeliveries(file.readText()) }.getOrNull()

data class RefreshResult(val previous: List<Delivery>?, val current: List<Delivery>)

/**
 * Single source of truth for the API key, the cached deliveries and Parcel's rate limits
 * (20 reads an hour, 20 additions a day; failed calls count too). Shared by the UI and the
 * background worker so they never spend the same budget twice.
 *
 * Production code uses [get]; tests build one directly with fakes for storage, network and time.
 */
class DeliveryRepository internal constructor(
    private val prefs: SharedPreferences,
    filesDir: File,
    private val client: ParcelClient = ParcelApi,
    private val clock: Clock = Clock.SYSTEM,
) {

    private val deliveriesFile = File(filesDir, "deliveries.json")
    private val carriersFile = File(filesDir, "carriers.json")
    private val mutex = Mutex()

    /**
     * The saved list as last read or written, so the app, the widget and the background check
     * don't each read and parse the file again. Safe because every write and delete of
     * [deliveriesFile] goes through this object, the only one in the app's only process (see [get]).
     * Null when not known yet; [Saved.list] is null when there's no saved list.
     */
    @Volatile private var saved: Saved? = null
    private class Saved(val list: List<Delivery>?)
    private val savedLock = Any()

    /** A look for a newer Courier, keeping its answers in the app's own settings. */
    internal fun updateCheck(installed: String, source: ReleaseSource) = UpdateCheck(prefs, installed, source, clock)

    private val _refreshes = MutableStateFlow(0)

    /**
     * Goes up each time a new list from Parcel is saved, whoever asked for it, so an open app shows
     * what a background check found instead of the list it had before.
     */
    val refreshes: StateFlow<Int> = _refreshes.asStateFlow()

    private fun setSaved(value: Saved?) = synchronized(savedLock) { saved = value }

    var apiKey: String?
        get() = prefs.getString(KEY_API, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit {
            if (value.isNullOrBlank()) remove(KEY_API) else putString(KEY_API, value.trim())
        }

    var notificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY, true)
        set(value) = prefs.edit { putBoolean(KEY_NOTIFY, value) }

    /** On-device AI (Gemini Nano) helpers: off unless the user turns them on in Settings. See [OnDeviceAi]. */
    var onDeviceAiEnabled: Boolean
        get() = prefs.getBoolean(KEY_ON_DEVICE_AI, false)
        set(value) = prefs.edit { putBoolean(KEY_ON_DEVICE_AI, value) }

    val lastUpdated: Long get() = prefs.getLong(KEY_LAST_UPDATED, 0)

    /** Last call to Parcel's list, successful or not (0 = never). */
    val lastAttempt: Long get() = prefs.getLong(KEY_LAST_ATTEMPT, 0)

    /**
     * Until when to leave Parcel alone after it said "too many requests" (0 = not limited). That
     * happens when another app on the same key (Parcel on a Mac or iPhone) has used the shared
     * hourly budget, which this device's own count can't see.
     */
    val rateLimitedUntil: Long get() = prefs.getLong(KEY_RATE_LIMITED_UNTIL, 0)

    /**
     * Parcel refused the API key (revoked, or Premium lapsed) [REJECTIONS_TO_BELIEVE] times running:
     * one refusal on its own could be a hiccup at Parcel's end. While set, background checks stay
     * off: they would only fail again, and each failed call still counts against the hourly limit.
     * Cleared by a successful refresh, a different key or signing out; opening the app still tries.
     */
    val keyRejected: Boolean get() = prefs.getInt(KEY_KEY_REJECTIONS, 0) >= REJECTIONS_TO_BELIEVE

    var refreshSettings: RefreshSettings
        get() = RefreshSettings(
            interval = RefreshInterval.entries.firstOrNull { it.name == prefs.getString(KEY_INTERVAL, null) }
                ?: RefreshInterval.MINUTES_15,
            dailyMinuteOfDay = prefs.getInt(KEY_DAILY_TIME, 8 * 60),
            smart = prefs.getBoolean(KEY_SMART, false),
        )
        set(value) = prefs.edit {
            putString(KEY_INTERVAL, value.interval.name)
            putInt(KEY_DAILY_TIME, value.dailyMinuteOfDay)
            putBoolean(KEY_SMART, value.smart)
        }

    var notificationSettings: NotificationSettings
        get() = NotificationSettings(
            level = NotifyLevel.entries.firstOrNull { it.name == prefs.getString(KEY_NOTIFY_LEVEL, null) }
                ?: NotifyLevel.STATUS,
            liveUpdates = prefs.getBoolean(KEY_LIVE, true),
            quietHours = prefs.getBoolean(KEY_QUIET, false),
            quietStart = prefs.getInt(KEY_QUIET_START, 22 * 60),
            quietEnd = prefs.getInt(KEY_QUIET_END, 7 * 60),
            morningSummary = prefs.getBoolean(KEY_MORNING_SUMMARY, true),
        )
        set(value) = prefs.edit {
            putString(KEY_NOTIFY_LEVEL, value.level.name)
            putBoolean(KEY_LIVE, value.liveUpdates)
            putBoolean(KEY_QUIET, value.quietHours)
            putInt(KEY_QUIET_START, value.quietStart)
            putInt(KEY_QUIET_END, value.quietEnd)
            putBoolean(KEY_MORNING_SUMMARY, value.morningSummary)
        }

    /** Deliveries the user muted from a notification or the detail screen. */
    val mutedDeliveries: Set<String> get() = idSet(KEY_MUTED)

    fun setMuted(id: String, muted: Boolean) = updateIdSet(KEY_MUTED) { if (muted) it + id else it - id }

    /** Deliveries whose live card the user swiped away or stopped; Google asks apps not to re-post them. */
    val liveDismissed: Set<String> get() = idSet(KEY_LIVE_DISMISSED)

    fun dismissLive(id: String) = updateIdSet(KEY_LIVE_DISMISSED) { it + id }

    /** Forget mutes and dismissals for deliveries that have left Parcel's list. */
    fun pruneNotificationState(currentIds: Set<String>) {
        updateIdSet(KEY_MUTED) { it intersect currentIds }
        updateIdSet(KEY_LIVE_DISMISSED) { it intersect currentIds }
    }

    @Synchronized
    private fun idSet(key: String): Set<String> = prefs.getStringSet(key, null)?.toSet().orEmpty()

    @Synchronized
    private fun updateIdSet(key: String, change: (Set<String>) -> Set<String>) {
        val before = idSet(key)
        val after = change(before)
        if (after != before) prefs.edit { putStringSet(key, after.toSet()) }
    }

    /** Carrier names from the saved list only (never fetches), for notifications. */
    fun cachedCarrierNames(): Map<String, String> =
        if (!carriersFile.exists()) emptyMap()
        else runCatching { parseCarriers(carriersFile.readText()).associate { it.code to it.name } }.getOrDefault(emptyMap())

    /** When the background check is planned for (0 = none), shown in Settings. */
    var nextCheckAt: Long
        get() = prefs.getLong(KEY_NEXT_CHECK, 0)
        set(value) = prefs.edit { putLong(KEY_NEXT_CHECK, value) }

    /**
     * The last day the morning summary was done (posted, or nothing was due), so it comes once a
     * day however many checks run in the morning. See [MorningSummary].
     */
    var morningSummaryDay: LocalDate?
        get() = prefs.getString(KEY_MORNING_SUMMARY_DAY, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        set(value) = prefs.edit { if (value == null) remove(KEY_MORNING_SUMMARY_DAY) else putString(KEY_MORNING_SUMMARY_DAY, value.toString()) }

    fun readsUsedThisHour(): Int = recent(KEY_READS, HOUR).size

    fun addsLeftToday(): Int = (ADD_LIMIT - recent(KEY_ADDS, DAY).size).coerceAtLeast(0)

    private fun minutesUntilReadAvailable(): Long {
        val oldest = recent(KEY_READS, HOUR).minOrNull() ?: return 0
        return ((oldest + HOUR - clock.nowMillis()) / 60_000 + 1).coerceAtLeast(1)
    }

    suspend fun cachedDeliveries(): List<Delivery>? {
        saved?.let { return it.list }
        return withContext(Dispatchers.IO) {
            // Under the lock, so a read that started before a write can't put the older list back afterwards.
            synchronized(savedLock) {
                saved ?: Saved(readDeliveriesFile(deliveriesFile)).also { saved = it }
            }.list
        }
    }

    /**
     * @param force ignore [minAgeMs] (pull to refresh).
     * @param reserve reads to leave untouched for the user; when set, a full budget skips quietly.
     * @return null when skipped: too soon, budget kept in reserve, or (unless [force]) Parcel
     *   recently said "too many requests" (see [rateLimitedUntil]).
     */
    suspend fun refresh(force: Boolean, reserve: Int = 0, minAgeMs: Long = 5 * MINUTE): RefreshResult? =
        // Off the main thread: saving, parsing and writing all touch the disk.
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val key = apiKey ?: throw ApiException("Add your Parcel API key in Settings.")
                val now = clock.nowMillis()
                if (!force && now - lastUpdated < minAgeMs) return@withContext null
                val cooldown = rateLimitedUntil
                if (now < cooldown) {
                    if (!force) return@withContext null
                    // Asking again now would very likely fail, and failed calls still count.
                    val minutes = (cooldown - now + MINUTE - 1) / MINUTE
                    throw ApiException(
                        "Parcel is limiting requests for this API key, probably because another device used it. " +
                            "Try again in $minutes min.",
                        rateLimited = true,
                    )
                }
                if (readsUsedThisHour() >= READ_LIMIT - reserve) {
                    if (reserve > 0) return@withContext null
                    throw ApiException(
                        "Parcel allows 20 refreshes an hour. Try again in ${minutesUntilReadAvailable()} min.",
                        rateLimited = true,
                    )
                }
                record(KEY_READS)
                prefs.edit { putLong(KEY_LAST_ATTEMPT, clock.nowMillis()) }
                val previous = cachedDeliveries()
                val json = try {
                    client.fetchDeliveriesJson(key)
                } catch (e: ApiException) {
                    if (e.rateLimited) prefs.edit { putLong(KEY_RATE_LIMITED_UNTIL, clock.nowMillis() + RATE_LIMIT_COOLDOWN) }
                    if (e.keyRejected) prefs.edit { putInt(KEY_KEY_REJECTIONS, prefs.getInt(KEY_KEY_REJECTIONS, 0) + 1) }
                    throw e
                }
                val current = parseDeliveries(json)
                val written = runCatching { writeFileAtomically(deliveriesFile, json) }
                // A failed write could leave anything in the file, so the next read goes back to it.
                setSaved(if (written.isSuccess) Saved(current) else null)
                written.getOrThrow()
                prefs.edit { putLong(KEY_LAST_UPDATED, clock.nowMillis()); remove(KEY_KEY_REJECTIONS) }
                _refreshes.update { it + 1 } // after the list and its time, which readers take together
                // Forget mutes and dismissed live cards for parcels that have left Parcel's list.
                pruneNotificationState(current.mapTo(HashSet()) { it.id })
                RefreshResult(previous, current)
            }
        }

    /**
     * Saves a new key. A key for a different account starts from an empty list, so the old
     * account's deliveries never show (or get compared for notifications) under the new one.
     * Waits for any refresh in progress, so it can't write old data afterwards.
     * @return true when the key changed.
     */
    suspend fun replaceApiKey(newKey: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val changed = newKey.trim() != apiKey
            apiKey = newKey
            if (changed) clearDeliveries()
            changed
        }
    }

    private fun clearDeliveries() {
        deliveriesFile.delete()
        // Read again next time rather than assume the delete worked.
        setSaved(null)
        // A different key has its own budget and standing, so the old one's cooldown and rejection don't apply.
        prefs.edit { remove(KEY_LAST_UPDATED); remove(KEY_LAST_ATTEMPT); remove(KEY_RATE_LIMITED_UNTIL); remove(KEY_KEY_REJECTIONS) }
    }

    /** Serialised with [refresh], [replaceApiKey] and [signOut], so the quota check and its record can't interleave. */
    suspend fun addDelivery(delivery: NewDelivery) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val key = apiKey ?: throw ApiException("Add your Parcel API key in Settings.")
            if (addsLeftToday() <= 0) {
                throw ApiException("Parcel allows 20 new deliveries a day. Add this one on your Mac, or try tomorrow.")
            }
            record(KEY_ADDS)
            client.addDelivery(key, delivery)
        }
    }

    /** Carrier list is public and changes daily at most, so cache it for a day. */
    suspend fun carriers(forceReload: Boolean = false): List<Carrier> = withContext(Dispatchers.IO) {
        val stale = !carriersFile.exists() ||
            clock.nowMillis() - carriersFile.lastModified() > DAY
        if (stale || forceReload) {
            runCatching {
                val json = client.fetchCarriersJson()
                parseCarriers(json) // validate before saving
                writeFileAtomically(carriersFile, json)
            }
        }
        if (carriersFile.exists()) runCatching { parseCarriers(carriersFile.readText()) }.getOrDefault(emptyList())
        else emptyList()
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        mutex.withLock {
            apiKey = null
            clearDeliveries()
        }
    }

    @Synchronized
    private fun recent(key: String, window: Long): List<Long> {
        val cutoff = clock.nowMillis() - window
        return prefs.getString(key, "").orEmpty().split(',')
            .mapNotNull { it.toLongOrNull() }
            .filter { it > cutoff }
    }

    @Synchronized
    private fun record(key: String) {
        val window = if (key == KEY_ADDS) DAY else HOUR
        val times = recent(key, window) + clock.nowMillis()
        // apply() updates the in-memory copy at once, so the next check in this process sees it.
        prefs.edit { putString(key, times.joinToString(",")) }
    }

    companion object {
        const val READ_LIMIT = 20
        const val ADD_LIMIT = 20
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private const val DAY = 24 * HOUR
        /** How long to back off after Parcel answers "too many requests". */
        internal const val RATE_LIMIT_COOLDOWN = 15 * MINUTE

        private const val KEY_API = "api_key"
        private const val KEY_NOTIFY = "notifications"
        private const val KEY_LAST_UPDATED = "last_updated"
        private const val KEY_LAST_ATTEMPT = "last_attempt"
        private const val KEY_RATE_LIMITED_UNTIL = "rate_limited_until"
        private const val KEY_KEY_REJECTIONS = "key_rejections"

        /** Refusals in a row before the key counts as rejected. */
        const val REJECTIONS_TO_BELIEVE = 2
        private const val KEY_READS = "read_times"
        private const val KEY_ADDS = "add_times"
        private const val KEY_INTERVAL = "refresh_interval"
        private const val KEY_DAILY_TIME = "refresh_daily_time"
        private const val KEY_SMART = "refresh_smart"
        private const val KEY_NEXT_CHECK = "next_check_at"
        private const val KEY_NOTIFY_LEVEL = "notify_level"
        private const val KEY_LIVE = "live_updates"
        private const val KEY_QUIET = "quiet_hours"
        private const val KEY_QUIET_START = "quiet_start"
        private const val KEY_QUIET_END = "quiet_end"
        private const val KEY_MUTED = "muted_deliveries"
        private const val KEY_LIVE_DISMISSED = "live_dismissed"
        private const val KEY_ON_DEVICE_AI = "on_device_ai"
        private const val KEY_MORNING_SUMMARY = "morning_summary"
        private const val KEY_MORNING_SUMMARY_DAY = "morning_summary_day"

        @Volatile private var instance: DeliveryRepository? = null

        fun get(context: Context): DeliveryRepository =
            instance ?: synchronized(this) {
                instance ?: context.applicationContext.let { app ->
                    DeliveryRepository(app.getSharedPreferences("courier", Context.MODE_PRIVATE), app.filesDir)
                }.also { instance = it }
            }
    }
}
