package com.ricmakepeace.courier.data

/** Where a barcode scan from the Add screen has got to. Kept pure so the steps can be tested. */
sealed interface ScanPhase {
    data object Idle : ScanPhase

    /** Checking the scanner module is on the phone (usually a moment). */
    data object Checking : ScanPhase

    /** Play services is downloading the module; [progress] is the fraction done, null while unknown. */
    data class Downloading(val progress: Float?) : ScanPhase

    /** The scanner's own screen has been asked for and is (or should be) open over the app. */
    data object Scanning : ScanPhase

    /** Getting ready: the scan button shows progress instead, and taps are ignored. */
    val busy: Boolean get() = this is Checking || this is Downloading

    /**
     * Whether a tap on the scan button starts a scan. Yes when idle, and also while [Scanning]: if
     * the scanner's screen never appeared, the button still works (the scanner itself drops a scan
     * that's superseded).
     */
    val acceptsTap: Boolean get() = !busy

    /**
     * What TalkBack says for the scan button while it's busy, or null when it isn't (then it reads
     * the visible "Scan barcode"). It starts with the visible wording and gives a download's
     * progress in quarters, so this live text changes only a few times, not at every percent.
     */
    val spokenStatus: String?
        get() = when (this) {
            Checking -> "Getting the barcode scanner ready"
            is Downloading -> {
                val quarter = progress?.let { (it * 4).toInt().coerceIn(0, 3) } ?: 0
                if (quarter == 0) "Downloading the barcode scanner" else "Downloading the barcode scanner, ${quarter * 25}%"
            }
            else -> null
        }

    fun next(event: ScanEvent): ScanPhase = when (event) {
        ScanEvent.Tap -> if (acceptsTap) Checking else this
        // A late progress report (after the scanner opened, or the scan ended) changes nothing.
        is ScanEvent.Progress -> if (busy) Downloading(event.fraction) else this
        ScanEvent.Launched -> if (busy) Scanning else this
        ScanEvent.Ended -> Idle
    }
}

sealed interface ScanEvent {
    /** The scan button (or the Scan shortcut). */
    data object Tap : ScanEvent

    /** The module download moved on. */
    data class Progress(val fraction: Float?) : ScanEvent

    /** The scanner's screen was asked for. */
    data object Launched : ScanEvent

    /** Done: scanned, cancelled, failed, or the Add screen was left. */
    data object Ended : ScanEvent
}
