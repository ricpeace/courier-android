package com.ricmakepeace.courier.data

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * WCAG contrast of the status tones: text 4.5:1 on the widget's tiles and the app's cards, icons 3:1 on
 * their circle (widget and list), and the map's outlines 3:1 on the light map.
 */
class StatusTonesTest {

    private fun luminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun contrast(a: Int, b: Int): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    // Row tiles: the fallback scheme's surfaceContainer, and the darkest/lightest wallpaper tones it
    // can be (neutral tone 92-95 in light mode, tone 12-20 in dark mode), plus the widget surface.
    private val lightBackgrounds = listOf(0xFFEDEDF9, 0xFFE6E6EE, 0xFFF0F0F7, 0xFFFAF8FF).map { it.toInt() }
    private val darkBackgrounds = listOf(0xFF1D1F28, 0xFF303036, 0xFF1E1F25, 0xFF11131B).map { it.toInt() }

    @Test fun whenTextIsReadableOnEveryBackground() {
        for (status in DeliveryStatus.entries) {
            val t = status.tone
            for (bg in lightBackgrounds) assertTrue("$status light", contrast(t.contentLight, bg) >= 4.5)
            for (bg in darkBackgrounds) assertTrue("$status dark", contrast(t.contentDark, bg) >= 4.5)
        }
    }

    @Test fun secondaryTextIsReadableOnTheTiles() {
        // The medium widget's "+2" and the update lines use onSurfaceVariant on the row tiles.
        assertTrue(contrast(CourierLightColors.onSurfaceVariant.toArgb(), 0xFFEDEDF9.toInt()) >= 4.5)
        assertTrue(contrast(CourierDarkColors.onSurfaceVariant.toArgb(), 0xFF1D1F28.toInt()) >= 4.5)
    }

    // The app uses the same tones as text (ui/Theme.kt, DeliveryStatus.textColor): the list's days
    // number on a card (surfaceContainer) and the latest stop's name on the map's stop card
    // (surfaceContainerHigh). Fallback schemes, plus greys at the wallpaper schemes' tones for those
    // roles (94 and 92 light, 12 and 17 dark): any hue at a tone has the same luminance.
    private val appCardsLight = listOf(CourierLightColors.surfaceContainer, CourierLightColors.surfaceContainerHigh)
        .map { it.toArgb() } + listOf(0xFFEEEEEE, 0xFFE8E8E8).map { it.toInt() }
    private val appCardsDark = listOf(CourierDarkColors.surfaceContainer, CourierDarkColors.surfaceContainerHigh)
        .map { it.toArgb() } + listOf(0xFF1F1F1F, 0xFF2A2A2A).map { it.toInt() }

    @Test fun statusTextIsReadableOnTheAppsCards() {
        for (status in DeliveryStatus.entries) {
            val t = status.tone
            for (bg in appCardsLight) assertTrue("$status light", contrast(t.contentLight, bg) >= 4.5)
            for (bg in appCardsDark) assertTrue("$status dark", contrast(t.contentDark, bg) >= 4.5)
        }
    }

    @Test fun accentColoursAreTooPaleForText() {
        // Why the app doesn't write text in DeliveryStatus.colorArgb: several fail 4.5:1 on a light card.
        val card = CourierLightColors.surfaceContainer.toArgb()
        assertTrue(contrast(DeliveryStatus.DELIVERED.colorArgb, card) < 4.5)
        assertTrue(contrast(DeliveryStatus.OUT_FOR_DELIVERY.colorArgb, card) < 4.5)
    }

    // OpenFreeMap's light ("liberty") style: every area fill and road colour, as drawn over its
    // background (fetched 14 Nov 2026). Water is the darkest, so the hardest for a dark outline.
    private val lightMap = listOf(
        0xFF9EBDFF, 0xFFFFCC88, 0xFFDCD9D6, 0xFFD8E0BD, 0xFFFFDAA6, 0xFFDEE3CD, 0xFFFFDDEE, 0xFFE2EBD6,
        0xFFE2ECD4, 0xFFEBE9E5, 0xFFE3EFD4, 0xFFECEECC, 0xFFE5EEED, 0xFFF5ECE0, 0xFFFFEEAA, 0xFFF7EFC3,
        0xFFFFF4C6, 0xFFF8F4F0, 0xFFFFFFFF,
    ).map { it.toInt() }

    @Test fun mapOutlinesStandOutOnTheLightMap() {
        // ui/DeliveryMap.kt outlines the route, pins and selection ring in the light-mode text tone:
        // the status's own for the line and latest stop, grey for other stops, blue for the ring.
        for (status in DeliveryStatus.entries) {
            for (bg in lightMap) assertTrue("$status on ${Integer.toHexString(bg)}", contrast(status.tone.contentLight, bg) >= 3.0)
        }
    }

    @Test fun bubbleCountsReadOnTheirHalo() {
        // The white count on the latest stop's bubble sits on a halo of the same shade.
        for (status in DeliveryStatus.entries) {
            assertTrue("$status", contrast(0xFFFFFFFF.toInt(), status.tone.contentLight) >= 4.5)
        }
    }

    @Test fun tonesPickTheirMode() {
        val t = DeliveryStatus.DELIVERED.tone
        assertEquals(t.contentLight, t.content(dark = false))
        assertEquals(t.contentDark, t.content(dark = true))
        assertEquals(t.containerLight, t.container(dark = false))
        assertEquals(t.containerDark, t.container(dark = true))
    }

    @Test fun iconsStandOutOnTheirCircle() {
        for (status in DeliveryStatus.entries) {
            val t = status.tone
            assertTrue("$status light", contrast(t.contentLight, t.containerLight) >= 3.0)
            assertTrue("$status dark", contrast(t.contentDark, t.containerDark) >= 3.0)
        }
    }
}
