package com.ricmakepeace.courier.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.ricmakepeace.courier.data.CourierDarkColors
import com.ricmakepeace.courier.data.CourierLightColors
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.tone

/** The status's accent colour, defined once on [DeliveryStatus] so notifications use the same one. */
val DeliveryStatus.color: Color get() = Color(colorArgb)

/**
 * The status's colour for text on Courier's cards. [color] is too pale for text there (Delivered
 * green is 1.9:1 on a light card, WCAG asks 4.5:1), so text takes the same hue's darker tone in
 * light mode and lighter tone in dark mode: the widget's tones, checked in StatusTonesTest.
 */
val DeliveryStatus.textColor: Color
    @Composable get() = Color(tone.content(isSystemInDarkTheme()))

/**
 * The status circle's fill and its icon colour: the widget's tonal pair (a light circle with a dark
 * icon in light mode, the other way round in dark mode). A white icon on [color] was as low as
 * 2.2:1; these are at least 3:1 in both modes (StatusTonesTest).
 */
val DeliveryStatus.circleColor: Color
    @Composable get() = Color(tone.container(isSystemInDarkTheme()))

/**
 * Material 3 Expressive: its springier motion, with the standard type and shape scales. Colours come from the wallpaper on Android 12
 * and later, and from Courier's blue before that.
 */
@Composable
fun CourierTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = if (Build.VERSION.SDK_INT >= 31) {
        val context = LocalContext.current
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (dark) CourierDarkColors else CourierLightColors
    }
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        typography = Typography(),
        shapes = Shapes(),
        content = content,
    )
}
