package com.ricmakepeace.courier.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What fits at each size and font scale: nothing may need more height than the size has. */
class WidgetLayoutTest {

    private val scales = listOf(1.0f, 1.3f, 2.0f)

    @Test fun nothingNeedsMoreRoomThanTheSizeHasAtAnyFontScale() {
        for (size in WidgetSizes.ALL) for (scale in scales) {
            val l = WidgetLayout(size, scale)
            val h = size.height.value
            val what = "$size at $scale"
            when {
                l.small -> assertTrue("$what: ${l.smallHeight()}", l.smallHeight() <= h)
                else -> {
                    assertTrue("$what: at least one row", l.rows >= 1)
                    assertTrue("$what: ${l.listHeight(l.rows)} > $h", l.listHeight(l.rows) <= h)
                }
            }
            assertTrue("$what message: ${l.messageHeight()}", l.messageHeight() <= h)
        }
    }

    @Test fun rowCountsAtNormalSizeMatchTheDesign() {
        assertEquals(4, WidgetLayout(WidgetSizes.LARGE_4, 1f).rows)
        assertEquals(3, WidgetLayout(WidgetSizes.LARGE_3, 1f).rows)
        assertEquals(3, WidgetLayout(WidgetSizes.MEDIUM_3, 1f).rows)
        assertEquals(2, WidgetLayout(WidgetSizes.MEDIUM_2, 1f).rows)
        assertEquals(52f, WidgetLayout(WidgetSizes.LARGE_4, 1f).largeRowHeight)
        assertEquals(2, WidgetLayout(WidgetSizes.SMALL, 1f).smallNameLines)
        assertTrue(WidgetLayout(WidgetSizes.SMALL, 1f).smallShowsStatus)
    }

    @Test fun largerFontsGetFewerTallerRows() {
        assertEquals(listOf(4, 3, 1), scales.map { WidgetLayout(WidgetSizes.LARGE_4, it).rows })
        assertEquals(listOf(3, 2, 1), scales.map { WidgetLayout(WidgetSizes.MEDIUM_3, it).rows })
        assertEquals(listOf(2, 1, 1), scales.map { WidgetLayout(WidgetSizes.MEDIUM_2, it).rows })
        val big = WidgetLayout(WidgetSizes.SMALL_MIN, 2f)
        assertEquals(1, big.smallNameLines)
        assertTrue(!big.smallShowsStatus) // the name first; the status label when there's room
        assertEquals(1, WidgetLayout(WidgetSizes.SMALL, 2f).smallNameLines)
    }

    @Test fun theMediumPlusLabelCostsNoRowAtAnyFontScale() {
        for (size in listOf(WidgetSizes.MEDIUM_2, WidgetSizes.MEDIUM_3)) for (scale in scales) {
            assertTrue("$size at $scale", WidgetLayout(size, scale).moreFitsInRow)
        }
        // Same rows as without it at the normal font size.
        assertEquals(2, WidgetLayout(WidgetSizes.MEDIUM_2, 1f).rows)
        assertEquals(3, WidgetLayout(WidgetSizes.MEDIUM_3, 1f).rows)
    }

    @Test fun theLastDeliveredRowShowsOnlyWhereItFits() {
        assertTrue(WidgetLayout(WidgetSizes.LARGE_3, 1f).emptyShowsLastDelivered)
        assertTrue(WidgetLayout(WidgetSizes.MEDIUM_2, 1f).emptyShowsLastDelivered)
        assertTrue(!WidgetLayout(WidgetSizes.MEDIUM_2, 2f).emptyShowsLastDelivered)
    }
}
