package com.sunmusic.app.ui.constellation

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * A soft dark pool behind text on the black-and-white sky, so bright stars or the Milky Way never
 * wash it out. It is drawn outside the text's bounds (no layout change) as a few stacked rounded
 * rectangles, darkest in the middle and feathering out at the edges, so it reads as a shadow rather
 * than a box. Does nothing when [enabled] is false.
 */
fun Modifier.softTextBacking(enabled: Boolean = true, reachScale: Float = 1f): Modifier = if (!enabled) this else drawBehind {
    // (horizontal reach dp, vertical reach dp, alpha): stacked, the middle is about 90% black
    val layers = arrayOf(
        floatArrayOf(28f, 16f, 0.16f),
        floatArrayOf(22f, 12f, 0.22f),
        floatArrayOf(16f, 8f, 0.3f),
        floatArrayOf(10f, 4f, 0.45f),
        floatArrayOf(4f, 1f, 0.45f)
    )
    for ((h, v, a) in layers) {
        val dx = (h * reachScale).dp.toPx(); val dy = (v * reachScale).dp.toPx()
        val sz = Size(size.width + dx * 2f, size.height + dy * 2f)
        val r = sz.height / 2f
        drawRoundRect(Color.Black.copy(alpha = a), Offset(-dx, -dy), sz, CornerRadius(r, r))
    }
}
