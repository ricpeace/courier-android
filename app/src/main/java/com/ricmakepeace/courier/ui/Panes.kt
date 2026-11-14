package com.ricmakepeace.courier.ui

/**
 * The app's screens, as one saved string: the list, Add, Settings, or a delivery ("detail:<id>").
 * The same route drives both layouts, so folding, unfolding or resizing never loses what's open.
 */
internal object Routes {
    const val LIST = "list"
    const val ADD = "add"
    const val SETTINGS = "settings"
    const val DETAIL = "detail:"

    /** What the second pane shows with nothing open beside the list. Never saved as a route. */
    const val NOTHING = "nothing"

    fun detail(id: String) = DETAIL + id
    fun detailId(route: String): String? = if (route.startsWith(DETAIL)) route.removePrefix(DETAIL) else null
}

/** How the screens change, so phones keep exactly the motion they had before big screens. */
internal enum class Motion {
    /** Add slides up over the screen below. */
    RISE,
    /** Add slides back down. */
    SINK,
    /** Back to the list: the list returns from the left. */
    BACK,
    /** Into a screen from the list: it comes in from the right. */
    FORWARD,
    /** Two panes: the second pane's content cross-fades while the list stays put. */
    FADE,
    /** The window changed between one pane and two: the list just moves, with nothing sliding. */
    NONE,
}

/** A two-pane split, measured from the start edge (left, or right in right-to-left languages). */
internal data class PaneSplit(val list: Int, val gap: Int)

/**
 * Material's list-detail layout: one pane on phones; on wider windows the list stays at the start
 * and everything else opens beside it.
 */
internal object Panes {
    /** Material's medium width: from here there's room to keep the list beside what's open. */
    const val MIN_WIDTH_DP = 600

    /**
     * Phones turned on their side are wide but short (about 400 dp); two panes there would squeeze
     * each top bar and list into a strip, so they stay one pane, as they always were.
     */
    const val MIN_HEIGHT_DP = 480

    /** Material's preferred list pane width. */
    const val LIST_WIDTH_DP = 360

    /** On medium windows the list never takes more than this share, so the detail stays readable. */
    const val LIST_MAX_SHARE = 0.45f

    /**
     * [minWidthDp] and [minHeightDp] are the window's size-class lower bounds (or its real size).
     * [smallestWidthDp] is the configuration's smallest width: the window's shorter side, without
     * the system bars. A phone never reaches 600 dp there, even on its side at the smallest display
     * size (which can make the whole window just over 480 dp tall), so phones always stay one pane.
     */
    fun isTwoPane(minWidthDp: Int, minHeightDp: Int, smallestWidthDp: Int): Boolean =
        minWidthDp >= MIN_WIDTH_DP && minHeightDp >= MIN_HEIGHT_DP && smallestWidthDp >= MIN_WIDTH_DP

    /** The screen the main area shows: everything on one pane; beside the list, the list itself becomes [Routes.NOTHING]. */
    fun mainRoute(route: String, twoPane: Boolean): String =
        if (twoPane && route == Routes.LIST) Routes.NOTHING else route

    /** The delivery to mark in the list: only when its detail is beside it. */
    fun selectedId(route: String, twoPane: Boolean): String? = if (twoPane) Routes.detailId(route) else null

    /** The FAB sits over the main area only when the list fills it. */
    fun mainHasFab(route: String, twoPane: Boolean, hasKey: Boolean): Boolean =
        !twoPane && route == Routes.LIST && hasKey

    /** The phone's motion is unchanged; beside the list, the second pane fades. [from] and [to] are [mainRoute]s. */
    fun motion(from: String, to: String, twoPane: Boolean): Motion = when {
        // Only a change of window swaps these two: unfolding with the list showing, or folding with nothing open.
        from == Routes.LIST && to == Routes.NOTHING || from == Routes.NOTHING && to == Routes.LIST -> Motion.NONE
        twoPane -> Motion.FADE
        to == Routes.ADD -> Motion.RISE
        from == Routes.ADD -> Motion.SINK
        to == Routes.LIST -> Motion.BACK
        else -> Motion.FORWARD
    }

    /**
     * Where the panes divide, in pixels from the start edge. A separating hinge (a foldable half
     * open like a book) is the divide: the list on one side, the rest on the other, nothing under
     * the fold. Otherwise the list gets its preferred width, at most [LIST_MAX_SHARE] of the window.
     *
     * [hingeStart] and [hingeEnd] are the hinge's edges, measured from the same start edge; null
     * when there's no such hinge. A hinge at or past either edge doesn't split anything.
     */
    fun split(width: Int, preferredList: Int, divider: Int, hingeStart: Int? = null, hingeEnd: Int? = null): PaneSplit {
        if (hingeStart != null && hingeEnd != null && hingeStart > 0 && hingeEnd < width && hingeEnd >= hingeStart) {
            return PaneSplit(list = hingeStart, gap = hingeEnd - hingeStart)
        }
        val list = minOf(preferredList, (width * LIST_MAX_SHARE).toInt())
        return PaneSplit(list = list, gap = divider)
    }

    /** A hinge's edges from the start edge, given its edges from the left: mirrored for right-to-left. */
    fun fromStart(left: Int, right: Int, width: Int, rtl: Boolean): Pair<Int, Int> =
        if (rtl) (width - right) to (width - left) else left to right
}
