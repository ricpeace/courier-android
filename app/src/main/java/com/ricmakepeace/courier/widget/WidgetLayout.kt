package com.ricmakepeace.courier.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.max

/**
 * The sizes the widget is drawn for ([androidx.glance.appwidget.SizeMode.Responsive]). The launcher
 * shows the largest that fits, stretched to the cell. Three layouts (approved mock-up "A · Delivery
 * list"), each in the row counts that fit:
 * - small (2×2): the next delivery on its own;
 * - medium (4×2): compact rows, no header;
 * - large (4×4): "Deliveries" header with the add button, rows, and a footer line.
 * Widths and heights follow Android's cell sizes (70 × cells − 30 dp: 2 cells = 110, 4 = 250).
 */
internal object WidgetSizes {
    val SMALL_MIN = DpSize(110.dp, 110.dp)
    val SMALL = DpSize(150.dp, 150.dp)
    val MEDIUM_2 = DpSize(250.dp, 110.dp)
    val MEDIUM_3 = DpSize(250.dp, 154.dp)
    val LARGE_3 = DpSize(250.dp, 272.dp)
    val LARGE_4 = DpSize(250.dp, 326.dp)
    val ALL = setOf(SMALL_MIN, SMALL, MEDIUM_2, MEDIUM_3, LARGE_3, LARGE_4)

    fun isLarge(size: DpSize) = size.width >= LARGE_3.width && size.height >= LARGE_3.height
    fun isMedium(size: DpSize) = size.width >= MEDIUM_2.width && !isLarge(size)
}

/**
 * How much fits at a size and font scale. Text is in sp, so it grows with the user's font size;
 * rows wrap their text, and these sums (in dp) decide how many rows, lines and extras are drawn so
 * nothing is cut off. Line heights are a TextView's at font scale 1 (about 1.35 × the text size).
 */
internal class WidgetLayout(val size: DpSize, val fontScale: Float) {
    private val s = fontScale.coerceAtLeast(1f).coerceAtMost(3f)

    val large = WidgetSizes.isLarge(size)
    val medium = WidgetSizes.isMedium(size)
    val small = !large && !medium

    /** Padding around everything: 16 dp, 12 dp for the compact layouts. */
    val padding: Int = if (large || (small && size.height >= WidgetSizes.SMALL.height)) 16 else 12

    private val height = size.height.value
    private val inner = height - 2 * padding

    private val nameLine = 19f * s // 14 sp
    private val smallLine = 16f * s // 12 sp
    private val titleLine = 21f * s // 16 sp

    /** A large row: 36 dp circle or the two text lines, plus 8 dp above and below. */
    val largeRowHeight = max(36f, nameLine + smallLine) + 2 * LARGE_ROW_PADDING

    /** A compact (medium) row: 32 dp circle or the two text lines, plus 3 dp above and below. */
    val compactRowHeight = max(32f, nameLine + smallLine) + 2 * COMPACT_ROW_PADDING

    val rowHeight = if (large) largeRowHeight else compactRowHeight

    /**
     * The medium layout's "+2" goes under the last row's "when": two 12 sp lines, never taller than
     * the row's own two text lines (14 + 12 sp), so it costs no row at any font scale.
     */
    val moreFitsInRow = 2 * smallLine <= max(32f, nameLine + smallLine)

    /** The large header: the 48 dp add button or the title and subtitle lines. */
    val headerHeight = max(48f, titleLine + smallLine)
    private val headerGap = 8f
    private val footerHeight = 8f + smallLine

    /** Room for the rows (and, in the large layout, the footer under them). */
    private val rowsRoom = if (large) inner - headerHeight - headerGap - footerHeight else inner

    /** How many delivery rows fit, 2 dp apart: up to 4 (large) or 3 (medium), at least 1. */
    val rows: Int = floor((rowsRoom + ROW_GAP) / (rowHeight + ROW_GAP)).toInt().coerceIn(1, if (large) 4 else 3)

    /** The height the rows (and header and footer) need, for tests: never more than [size]. */
    fun listHeight(count: Int): Float {
        val rowsHeight = count * rowHeight + (count - 1).coerceAtLeast(0) * ROW_GAP
        return 2 * padding + rowsHeight + if (large) headerHeight + headerGap + footerHeight else 0f
    }

    /** Nothing on the way: room for the message line(s) and, if it fits, the last delivered row. */
    private val messageHeight = nameLine * if (s > 1.15f) 2 else 1
    private val emptyRoom = if (large) inner - headerHeight - headerGap else inner
    val emptyShowsLastDelivered = emptyRoom >= rowHeight + 8 + messageHeight

    // The small layout: status circle and "when" on top, the name and status label at the bottom.
    val smallCircle = if (size.height >= WidgetSizes.SMALL.height) 40 else 32
    private val smallTop = max(smallCircle.toFloat(), smallLine)
    private val smallStatus = smallLine

    /** The name's lines: 2 when there's room (and the widget isn't the smallest), else 1. */
    val smallNameLines: Int =
        if (size.height >= WidgetSizes.SMALL.height && smallTop + 2 * titleLine + smallStatus <= inner) 2 else 1

    /** The status label under the name, when it fits. */
    val smallShowsStatus = smallTop + smallNameLines * titleLine + smallStatus <= inner

    /** The small layout's height, for tests. */
    fun smallHeight(): Float = 2 * padding + smallTop + smallNameLines * titleLine + if (smallShowsStatus) smallStatus else 0f

    // A message ("Connect Courier to Parcel"): its title may wrap to 3 lines in a narrow widget, 2 in
    // a wide one; the detail line(s) under it only when there's room for both.
    private val messageDetail = 2 * smallLine + 4
    private val titleLinesWanted = if (size.width.value < 200) 3 else 2
    val messageShowsDetail = inner >= titleLinesWanted * nameLine + messageDetail
    val messageTitleLines: Int =
        if (messageShowsDetail) titleLinesWanted else floor(inner / nameLine).toInt().coerceIn(1, 3)

    fun messageHeight(): Float = 2 * padding + messageTitleLines * nameLine + if (messageShowsDetail) messageDetail else 0f

    companion object {
        const val ROW_GAP = 2f
        const val LARGE_ROW_PADDING = 8f
        const val COMPACT_ROW_PADDING = 3f
    }
}
