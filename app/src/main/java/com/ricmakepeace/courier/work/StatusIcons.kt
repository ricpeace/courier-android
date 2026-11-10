package com.ricmakepeace.courier.work

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.core.graphics.withTranslation
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import com.ricmakepeace.courier.data.DeliveryStatus
import com.ricmakepeace.courier.data.icon
import java.util.concurrent.ConcurrentHashMap

/**
 * Draws the app's own status icons (the same ones as in the list) for notifications, so the
 * shade and the watch show the same symbols. Android tints the small icon with the status colour.
 */
object StatusIcons {
    private const val SIZE_PX = 96
    private val cache = ConcurrentHashMap<String, Bitmap>()

    fun forStatus(status: DeliveryStatus): IconCompat =
        IconCompat.createWithBitmap(render("status-${status.name}", status.icon, android.graphics.Color.WHITE))

    /** The van that moves along the live card's journey bar. */
    fun tracker(color: Int): IconCompat =
        IconCompat.createWithBitmap(render("tracker-$color", Icons.Rounded.LocalShipping, color))

    private fun render(key: String, vector: ImageVector, color: Int): Bitmap = cache.getOrPut(key) {
        val bitmap = createBitmap(SIZE_PX, SIZE_PX)
        val canvas = Canvas(bitmap)
        canvas.scale(SIZE_PX / vector.viewportWidth, SIZE_PX / vector.viewportHeight)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
        drawGroup(canvas, vector.root, paint)
        bitmap
    }

    private fun drawGroup(canvas: Canvas, group: VectorGroup, paint: Paint) {
        canvas.withTranslation(group.translationX + group.pivotX, group.translationY + group.pivotY) {
            rotate(group.rotation)
            scale(group.scaleX, group.scaleY)
            translate(-group.pivotX, -group.pivotY)
            for (node in group) {
                when (node) {
                    is VectorGroup -> drawGroup(canvas, node, paint)
                    is VectorPath -> {
                        val path = PathParser().addPathNodes(node.pathData).toPath().asAndroidPath()
                        path.fillType = if (node.pathFillType == PathFillType.EvenOdd) Path.FillType.EVEN_ODD
                        else Path.FillType.WINDING
                        canvas.drawPath(path, paint)
                    }
                }
            }
        }
    }
}
