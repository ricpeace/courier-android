package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanPhaseTest {

    private fun ScanPhase.then(vararg events: ScanEvent) = events.fold(this) { p, e -> p.next(e) }

    @Test
    fun scannerAlreadyOnThePhone() {
        val opened = ScanPhase.Idle.then(ScanEvent.Tap, ScanEvent.Launched)
        assertEquals(ScanPhase.Scanning, opened)
        assertEquals(ScanPhase.Idle, opened.next(ScanEvent.Ended))
    }

    @Test
    fun downloadThenScan() {
        val p = ScanPhase.Idle.then(ScanEvent.Tap, ScanEvent.Progress(null), ScanEvent.Progress(0.4f))
        assertEquals(ScanPhase.Downloading(0.4f), p)
        assertTrue(p.busy)
        assertEquals(ScanPhase.Scanning, p.next(ScanEvent.Launched))
    }

    @Test
    fun tapsAreIgnoredWhileGettingReady() {
        assertEquals(ScanPhase.Checking, ScanPhase.Checking.next(ScanEvent.Tap))
        assertEquals(ScanPhase.Downloading(0.5f), ScanPhase.Downloading(0.5f).next(ScanEvent.Tap))
    }

    @Test
    fun aTapWhileScanningStartsAgain() {
        // The scanner's screen never appeared: the button still works.
        assertTrue(ScanPhase.Scanning.acceptsTap)
        assertEquals(ScanPhase.Checking, ScanPhase.Scanning.next(ScanEvent.Tap))
    }

    @Test
    fun lateProgressCantBringTheSpinnerBack() {
        assertEquals(ScanPhase.Idle, ScanPhase.Idle.next(ScanEvent.Progress(0.9f)))
        assertEquals(ScanPhase.Scanning, ScanPhase.Scanning.next(ScanEvent.Progress(1f)))
        assertEquals(ScanPhase.Idle, ScanPhase.Idle.next(ScanEvent.Launched))
    }

    @Test
    fun cancelledFailedOrLeftAllEndIdle() {
        for (p in listOf(ScanPhase.Checking, ScanPhase.Downloading(null), ScanPhase.Scanning, ScanPhase.Idle)) {
            assertEquals(ScanPhase.Idle, p.next(ScanEvent.Ended))
            assertFalse(p.next(ScanEvent.Ended).busy)
        }
    }

    @Test
    fun spokenStatusChangesOnlyBetweenStepsAndQuarters() {
        assertEquals(null, ScanPhase.Idle.spokenStatus)
        assertEquals(null, ScanPhase.Scanning.spokenStatus)
        assertEquals("Getting the barcode scanner ready", ScanPhase.Checking.spokenStatus)
        assertEquals("Downloading the barcode scanner", ScanPhase.Downloading(null).spokenStatus)
        assertEquals("Downloading the barcode scanner", ScanPhase.Downloading(0.24f).spokenStatus)
        assertEquals("Downloading the barcode scanner, 25%", ScanPhase.Downloading(0.25f).spokenStatus)
        assertEquals("Downloading the barcode scanner, 50%", ScanPhase.Downloading(0.6f).spokenStatus)
        // Never "100%" while still downloading: the last quarter reads 75% until it's done.
        assertEquals("Downloading the barcode scanner, 75%", ScanPhase.Downloading(1f).spokenStatus)
        // 101 visible percent steps make at most four distinct announcements.
        val spoken = (0..100).map { ScanPhase.Downloading(it / 100f).spokenStatus }.distinct()
        assertEquals(4, spoken.size)
    }
}
