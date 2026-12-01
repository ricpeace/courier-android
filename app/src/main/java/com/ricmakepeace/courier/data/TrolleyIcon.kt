package com.ricmakepeace.courier.data

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp

/**
 * Material Symbols "trolley" (Rounded, filled): boxes on a cart, for out for delivery. It isn't in
 * material-icons-extended, so it's built here from the symbol's path (960-unit grid, y from -960,
 * hence the group's shift). Tinted like any icon. The widget has the same path as
 * res/drawable/widget_ic_trolley.xml.
 */
val TrolleyIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Rounded.Trolley",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f,
    ).apply {
        group(translationY = 960f) {
            addPath(pathData = PathParser().parsePathString(TROLLEY_PATH).toNodes(), fill = SolidColor(Color.Black))
        }
    }.build()
}

private const val TROLLEY_PATH =
    "M800-280H240q-33 0-56.5-23.5T160-360v-400h-40q-17 0-28.5-11.5T80-800q0-17 11.5-28.5T120-840h40q33 0 56.5 23.5T240-760v400h560q17 0 28.5 11.5T840-320q0 17-11.5 28.5T800-280ZM240-80q-33 0-56.5-23.5T160-160q0-33 23.5-56.5T240-240q33 0 56.5 23.5T320-160q0 33-23.5 56.5T240-80Zm80-320q-17 0-28.5-11.5T280-440v-160q0-17 11.5-28.5T320-640h160q17 0 28.5 11.5T520-600v160q0 17-11.5 28.5T480-400H320Zm280 0q-17 0-28.5-11.5T560-440v-160q0-17 11.5-28.5T600-640h160q17 0 28.5 11.5T800-600v160q0 17-11.5 28.5T760-400H600Zm103.5 296.5Q680-127 680-160t23.5-56.5Q727-240 760-240t56.5 23.5Q840-193 840-160t-23.5 56.5Q793-80 760-80t-56.5-23.5Z"
