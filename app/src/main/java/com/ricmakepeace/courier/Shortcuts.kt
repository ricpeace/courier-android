package com.ricmakepeace.courier

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.ricmakepeace.courier.data.AppShortcut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Publishes the launcher shortcuts ([AppShortcut]) to match whether Courier is connected to Parcel. */
object Shortcuts {

    /**
     * Connected: publishes (or refreshes) the shortcuts and re-enables any the user pinned earlier.
     * Not connected: removes them, and disables pinned ones with a message instead of leaving them dead.
     * Android rate-limits these calls only for apps in the background; this runs while the app is open.
     */
    suspend fun sync(context: Context, connected: Boolean) = lock.withLock {
        // One at a time, in the order asked (the lock is fair), so a quick sign-out then
        // reconnect can't end with the shortcuts removed. Binder calls, so off the main thread.
        withContext(Dispatchers.IO) {
            val wanted = AppShortcut.published(connected)
            if (wanted.isNotEmpty()) {
                val infos = wanted.map { info(context, it) }
                // Separately: pinned ones disabled at sign-out come back even if publishing fails.
                runCatching { ShortcutManagerCompat.enableShortcuts(context, infos) }
                runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, infos) }
            } else {
                runCatching { ShortcutManagerCompat.removeAllDynamicShortcuts(context) }
                runCatching {
                    ShortcutManagerCompat.disableShortcuts(
                        context,
                        AppShortcut.entries.map { it.id },
                        AppShortcut.DISABLED_MESSAGE,
                    )
                }
            }
        }
    }

    private val lock = Mutex()

    /** Tells the launcher a shortcut's action was used (from the shortcut or inside the app), for its ranking. */
    fun reportUsed(context: Context, shortcut: AppShortcut) {
        runCatching { ShortcutManagerCompat.reportShortcutUsed(context, shortcut.id) }
    }

    private fun info(context: Context, shortcut: AppShortcut): ShortcutInfoCompat {
        val icon = when (shortcut) {
            AppShortcut.ADD -> R.drawable.shortcut_add
            AppShortcut.SCAN -> R.drawable.shortcut_scan
        }
        return ShortcutInfoCompat.Builder(context, shortcut.id)
            .setShortLabel(shortcut.shortLabel)
            .setLongLabel(shortcut.longLabel)
            .setRank(shortcut.rank)
            .setIcon(IconCompat.createWithResource(context, icon))
            .setIntent(Intent(shortcut.action).setClass(context, MainActivity::class.java))
            .build()
    }
}
