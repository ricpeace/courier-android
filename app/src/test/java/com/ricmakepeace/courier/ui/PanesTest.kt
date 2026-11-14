package com.ricmakepeace.courier.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One pane or two, what each shows, how it moves, and where a foldable's panes divide. */
class PanesTest {

    private val detail = Routes.detail("abc")
    private val all = listOf(Routes.LIST, Routes.ADD, Routes.SETTINGS, detail)

    @Test fun phonesFoldedFoldablesAndPhonesOnTheirSideStayOnePane() {
        assertFalse(Panes.isTwoPane(0, 900, 412)) // phone, upright
        assertFalse(Panes.isTwoPane(0, 480, 411)) // folded foldable's cover screen
        assertFalse(Panes.isTwoPane(840, 0, 412)) // phone on its side: wide but short
        assertFalse(Panes.isTwoPane(600, 0, 412))
    }

    @Test fun aPhoneOnItsSideAtTheSmallestDisplaySizeStaysOnePane() {
        // Tall enough to pass the window-height test (about 490 dp with the bars), but its smallest width gives it away.
        assertFalse(Panes.isTwoPane(840, 480, 450))
    }

    @Test fun mediumAndExpandedWindowsGetTwoPanes() {
        assertTrue(Panes.isTwoPane(600, 900, 673)) // unfolded Fold upright (about 700 x 840 dp)
        assertTrue(Panes.isTwoPane(840, 480, 673)) // unfolded Fold on its side
        assertTrue(Panes.isTwoPane(600, 900, 800)) // tablet upright
        assertTrue(Panes.isTwoPane(1200, 480, 752)) // tablet on its side
    }

    @Test fun aNarrowSplitScreenWindowOnATabletStaysOnePane() {
        assertFalse(Panes.isTwoPane(0, 900, 400))
    }

    @Test fun onOnePaneEveryRouteShowsAsItself() {
        for (r in all) assertEquals(r, Panes.mainRoute(r, twoPane = false))
    }

    @Test fun besideTheListTheListRouteLeavesTheSecondPaneEmpty() {
        assertEquals(Routes.NOTHING, Panes.mainRoute(Routes.LIST, twoPane = true))
        for (r in all - Routes.LIST) assertEquals(r, Panes.mainRoute(r, twoPane = true))
    }

    @Test fun onlyAnOpenDeliveryBesideTheListIsSelected() {
        assertEquals("abc", Panes.selectedId(detail, twoPane = true))
        assertNull(Panes.selectedId(detail, twoPane = false))
        assertNull(Panes.selectedId(Routes.ADD, twoPane = true))
        assertNull(Panes.selectedId(Routes.LIST, twoPane = true))
    }

    @Test fun anIdMayItselfContainTheRoutePrefix() {
        assertEquals("detail:x", Routes.detailId(Routes.detail("detail:x")))
        assertNull(Routes.detailId(Routes.SETTINGS))
    }

    @Test fun theSnackbarClearsTheButtonOnlyWhereTheButtonIs() {
        assertTrue(Panes.mainHasFab(Routes.LIST, twoPane = false, hasKey = true))
        assertFalse(Panes.mainHasFab(Routes.LIST, twoPane = false, hasKey = false)) // no key, no add button
        assertFalse(Panes.mainHasFab(detail, twoPane = false, hasKey = true))
        assertFalse(Panes.mainHasFab(Routes.LIST, twoPane = true, hasKey = true)) // the button is in the list pane
    }

    @Test fun phoneMotionIsWhatItWasBeforeTwoPanes() {
        // The rules CourierApp had: Add rises and sinks; to the list goes back; anything else goes forward.
        assertEquals(Motion.RISE, Panes.motion(Routes.LIST, Routes.ADD, twoPane = false))
        assertEquals(Motion.SINK, Panes.motion(Routes.ADD, Routes.LIST, twoPane = false))
        assertEquals(Motion.SINK, Panes.motion(Routes.ADD, detail, twoPane = false))
        assertEquals(Motion.BACK, Panes.motion(detail, Routes.LIST, twoPane = false))
        assertEquals(Motion.BACK, Panes.motion(Routes.SETTINGS, Routes.LIST, twoPane = false))
        assertEquals(Motion.FORWARD, Panes.motion(Routes.LIST, detail, twoPane = false))
        assertEquals(Motion.FORWARD, Panes.motion(Routes.LIST, Routes.SETTINGS, twoPane = false))
    }

    @Test fun besideTheListTheSecondPaneFades() {
        val shown = listOf(Routes.NOTHING, Routes.ADD, Routes.SETTINGS, detail, Routes.detail("other"))
        for (from in shown) for (to in shown) if (from != to) {
            assertEquals("$from -> $to", Motion.FADE, Panes.motion(from, to, twoPane = true))
        }
    }

    @Test fun foldingOrUnfoldingOnTheListSlidesNothing() {
        assertEquals(Motion.NONE, Panes.motion(Routes.LIST, Routes.NOTHING, twoPane = true))
        assertEquals(Motion.NONE, Panes.motion(Routes.NOTHING, Routes.LIST, twoPane = false))
    }

    @Test fun withoutAHingeTheListGetsItsPreferredWidth() {
        assertEquals(PaneSplit(list = 360, gap = 1), Panes.split(1280, 360, 1))
        assertEquals(PaneSplit(list = 360, gap = 1), Panes.split(841, 360, 1))
    }

    @Test fun onMediumWindowsTheListGivesWaySoTheDetailStaysReadable() {
        assertEquals(270, Panes.split(600, 360, 1).list)
        assertEquals(315, Panes.split(700, 360, 1).list)
    }

    @Test fun aSeparatingHingeIsTheDivide() {
        // Pixel Fold, half open like a book: 2208 px wide, hinge in the middle.
        val s = Panes.split(2208, 945, 3, hingeStart = 1104, hingeEnd = 1104)
        assertEquals(PaneSplit(list = 1104, gap = 0), s)
        // A hinge with width: nothing is drawn under it.
        assertEquals(PaneSplit(list = 1000, gap = 40), Panes.split(2080, 945, 3, hingeStart = 1000, hingeEnd = 1040))
    }

    @Test fun aHingeAtOrPastAnEdgeSplitsNothing() {
        // Split screen beside the fold: the window touches the hinge but doesn't straddle it.
        assertEquals(PaneSplit(360, 1), Panes.split(1280, 360, 1, hingeStart = 0, hingeEnd = 0))
        assertEquals(PaneSplit(360, 1), Panes.split(1280, 360, 1, hingeStart = 1280, hingeEnd = 1300))
        assertEquals(PaneSplit(360, 1), Panes.split(1280, 360, 1, hingeStart = -20, hingeEnd = 0))
    }

    @Test fun rightToLeftMeasuresTheHingeFromTheRight() {
        assertEquals(1000 to 1040, Panes.fromStart(left = 1000, right = 1040, width = 2000, rtl = false))
        assertEquals(960 to 1000, Panes.fromStart(left = 1000, right = 1040, width = 2000, rtl = true))
    }

    @Test fun wideContentIsCentredAndNarrowContentFillsItsSpace() {
        assertEquals(0.dp, sideInset(412.dp, FormMaxWidth)) // a phone: unchanged
        assertEquals(0.dp, sideInset(640.dp, FormMaxWidth))
        assertEquals(140.dp, sideInset(920.dp, FormMaxWidth))
        assertEquals(40.dp, sideInset(920.dp, ReadingMaxWidth))
    }
}
