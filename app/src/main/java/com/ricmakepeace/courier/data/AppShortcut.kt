package com.ricmakepeace.courier.data

/**
 * The launcher icon's long-press shortcuts. Each opens MainActivity with its [action]. They're
 * dynamic rather than declared in shortcuts.xml so they can be hidden while Courier isn't
 * connected to Parcel (adding needs an API key).
 */
enum class AppShortcut(
    val id: String,
    val action: String,
    /** Shown on a pinned shortcut; at most 10 characters, as Android recommends. */
    val shortLabel: String,
    /** Shown in the long-press menu when there's room. */
    val longLabel: String,
    /** Order in the long-press menu, 0 first. */
    val rank: Int,
) {
    ADD("add", "com.ricmakepeace.courier.action.ADD", "Add", "Add delivery", 0),
    SCAN("scan", "com.ricmakepeace.courier.action.SCAN", "Scan", "Scan barcode", 1);

    companion object {
        /** Shown on a pinned shortcut that's been disabled because Courier was disconnected. */
        const val DISABLED_MESSAGE = "Connect Courier to Parcel to use this"

        /** The shortcuts to publish: all of them while connected to Parcel, none otherwise. */
        fun published(connected: Boolean): List<AppShortcut> = if (connected) entries.toList() else emptyList()

        /** The shortcut an intent's action belongs to, if any. */
        fun forAction(action: String?): AppShortcut? = entries.firstOrNull { it.action == action }
    }
}
