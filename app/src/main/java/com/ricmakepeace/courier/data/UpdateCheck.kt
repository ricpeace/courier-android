package com.ricmakepeace.courier.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Where the newest published version is looked up; an interface so tests can stand in for GitHub. */
fun interface ReleaseSource {
    /** The newest release's tag ("v1.2"), or null when nothing is published. Throws when GitHub can't be asked. */
    suspend fun latestTag(): String?
}

/** Courier's public releases on GitHub. The request says nothing about the user, the phone or its version. */
object GitHubReleases : ReleaseSource {
    /** Where the user gets a new version. Fixed here, never taken from the reply. */
    const val PAGE = "https://github.com/ricpeace/courier-android/releases/latest"
    private const val API = "https://api.github.com/repos/ricpeace/courier-android/releases/latest"

    override suspend fun latestTag(): String? = withContext(Dispatchers.IO) {
        val conn = URL(API).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            // GitHub refuses requests without one.
            conn.setRequestProperty("User-Agent", "Courier-Android")
            when (val code = conn.responseCode) {
                200 -> JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).stringOrNull("tag_name")
                404 -> null
                else -> throw IOException("GitHub answered $code")
            }
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Tells the user when a newer Courier is out: installs from GitHub don't update themselves. Asks at
 * most once a day, and only when the app is opened. It never downloads or installs anything.
 */
class UpdateCheck internal constructor(
    private val prefs: SharedPreferences,
    /** The version running now ("1.1"). */
    private val installed: String,
    private val source: ReleaseSource = GitHubReleases,
    private val clock: Clock = Clock.SYSTEM,
) {
    /** The newer version last found ("1.2"), or null when this is the newest known. */
    val available: String? get() = prefs.getString(KEY_LATEST, null)?.takeIf { isNewer(it, installed) }

    /** [available], unless the user has already said "Not now" to that version. */
    val toAnnounce: String? get() = available?.takeIf { it != prefs.getString(KEY_DISMISSED, null) }

    fun dismiss() = prefs.edit { putString(KEY_DISMISSED, available) }

    /** Asks GitHub if a day has passed. A failed try (offline, say) isn't counted, so the next opening tries again. */
    suspend fun checkIfDue() {
        val now = clock.nowMillis()
        // A time in the future means the phone's clock was put back: ask again.
        if (now - prefs.getLong(KEY_CHECKED, 0) in 0 until DAY_MS) return
        val tag = try {
            source.latestTag()
        } catch (e: IOException) {
            return
        } catch (e: org.json.JSONException) {
            return
        }
        prefs.edit {
            putLong(KEY_CHECKED, now)
            putString(KEY_LATEST, tag?.removePrefix("v"))
        }
    }

    companion object {
        private const val KEY_CHECKED = "update_checked"
        private const val KEY_LATEST = "update_latest"
        private const val KEY_DISMISSED = "update_dismissed"
        private const val DAY_MS = 24 * 60 * 60_000L

        /** Whether [other] is a later version than [than], number by number (1.10 is after 1.9). False for anything else. */
        internal fun isNewer(other: String, than: String): Boolean {
            val a = numbers(other) ?: return false
            val b = numbers(than) ?: return false
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }

        private fun numbers(version: String): List<Int>? =
            version.split('.').map { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return null }
    }
}
