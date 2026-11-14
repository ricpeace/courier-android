package com.ricmakepeace.courier.data

/**
 * A status's pair of tones for light and dark mode (0xAARRGGBB): [container] fills the circle
 * behind the status icon, [content] is the icon and the "when" text. In light mode the container is
 * light and the content dark; in dark mode the other way round.
 *
 * Fixed, never taken from the wallpaper, so a status keeps its colour on every phone (as the map
 * keeps its colours). Checked in StatusTonesTest: content on its container is at least 3:1 (an
 * icon) and content on the widget's row tiles at least 4.5:1 (text).
 */
data class StatusTone(
    val contentLight: Int,
    val containerLight: Int,
    val contentDark: Int,
    val containerDark: Int,
) {
    fun content(dark: Boolean): Int = if (dark) contentDark else contentLight

    fun container(dark: Boolean): Int = if (dark) containerDark else containerLight
}

private val ORANGE = StatusTone(0xFF8A4B00.toInt(), 0xFFFFE2C2.toInt(), 0xFFFFB86E.toInt(), 0xFF693C00.toInt())
private val PURPLE = StatusTone(0xFF7A2AA6.toInt(), 0xFFF3DAFF.toInt(), 0xFFE4B4FF.toInt(), 0xFF5F1388.toInt())
private val BLUE = StatusTone(0xFF0051DF.toInt(), 0xFFDCE2FF.toInt(), 0xFFB5C4FF.toInt(), 0xFF003DA8.toInt())
private val TEAL = StatusTone(0xFF00687A.toInt(), 0xFFCFF1F8.toInt(), 0xFF82D3E8.toInt(), 0xFF004E5C.toInt())
private val GREEN = StatusTone(0xFF1E6B33.toInt(), 0xFFCDEFD5.toInt(), 0xFF94D8A2.toInt(), 0xFF035323.toInt())
private val RED = StatusTone(0xFFBA1A1A.toInt(), 0xFFFFDAD6.toInt(), 0xFFFFB4AB.toInt(), 0xFF93000A.toInt())
private val GREY = StatusTone(0xFF5D5E66.toInt(), 0xFFE2E2EA.toInt(), 0xFFC6C6D0.toInt(), 0xFF45464F.toInt())

/** The status's tones; the same hues as [DeliveryStatus.colorArgb], darkened or lightened for text. */
val DeliveryStatus.tone: StatusTone
    get() = when (this) {
        DeliveryStatus.OUT_FOR_DELIVERY -> ORANGE
        DeliveryStatus.READY_FOR_PICKUP -> PURPLE
        DeliveryStatus.IN_TRANSIT -> BLUE
        DeliveryStatus.INFO_RECEIVED -> TEAL
        DeliveryStatus.DELIVERED -> GREEN
        DeliveryStatus.FAILED_ATTEMPT, DeliveryStatus.EXCEPTION -> RED
        DeliveryStatus.FROZEN, DeliveryStatus.NOT_FOUND -> GREY
    }
