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
    fun cancelledTimedOutOrLeftAllEndIdle() {
        for (p in listOf(ScanPhase.Checking, ScanPhase.Downloading(null), ScanPhase.Scanning, ScanPhase.Idle)) {
            assertEquals(ScanPhase.Idle, p.next(ScanEvent.Ended))
            assertFalse(p.next(ScanEvent.Ended).busy)
        }
    }
}
