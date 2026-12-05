package com.sunmusic.app.ui.constellation

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Icons of the constellation look: drawn from stars, orbits and fine lines instead of Material shapes. */
enum class SpaceIcon {
    // Navigation
    LIBRARY, PLAYING, PLAYLISTS, STATS, SETTINGS,
    // Now Playing panels
    DISCS, QUEUE, EQ, LYRICS,
    // Now Playing actions
    SHUFFLE, REPEAT, REPEAT_ONE, LIKE, LIKED, PLAYLIST_ADD, PLAYLIST_ADDED, DISMISS
}

/**
 * Draws a [SpaceIcon] in [tint]. With [glow] (selected / active) its stars get a soft halo. Pass a
 * [contentDescription] when the icon is the only label of its control.
 */
@Composable
fun SpaceGlyph(
    icon: SpaceIcon,
    tint: Color,
    modifier: Modifier = Modifier,
    glow: Boolean = false,
    contentDescription: String? = null
) {
    val m = if (contentDescription != null) modifier.semantics { this.contentDescription = contentDescription } else modifier
    Canvas(m) { drawSpaceIcon(icon, tint, glow) }
}

private fun DrawScope.drawSpaceIcon(icon: SpaceIcon, tint: Color, glow: Boolean) {
    val s = size.minDimension
    val line = (s / 13f).coerceAtLeast(1.2.dp.toPx())
    val faint = tint.copy(alpha = 0.55f)
    fun at(x: Float, y: Float) = Offset(size.width / 2f + (x - 0.5f) * s, size.height / 2f + (y - 0.5f) * s)
    fun star(c: Offset, r: Float) {
        if (glow) drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.45f), Color.Transparent), center = c, radius = r * 3.2f), r * 3.2f, c)
        drawCircle(tint, r, c)
    }
    /** A four-pointed sparkle centred on [c]. */
    fun sparkle(c: Offset, r: Float, fill: Boolean = true) {
        val p = Path().apply {
            moveTo(c.x, c.y - r)
            quadraticTo(c.x, c.y, c.x + r, c.y)
            quadraticTo(c.x, c.y, c.x, c.y + r)
            quadraticTo(c.x, c.y, c.x - r, c.y)
            quadraticTo(c.x, c.y, c.x, c.y - r)
            close()
        }
        if (glow) drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.4f), Color.Transparent), center = c, radius = r * 1.8f), r * 1.8f, c)
        if (fill) drawPath(p, tint) else drawPath(p, tint, style = Stroke(line * 0.8f, join = StrokeJoin.Round))
    }
    fun textLine(y: Float, x0: Float, x1: Float) = drawLine(tint.copy(alpha = 0.75f), at(x0, y), at(x1, y), line, StrokeCap.Round)

    when (icon) {
        SpaceIcon.LIBRARY -> {
            val pts = listOf(at(0.10f, 0.72f), at(0.36f, 0.40f), at(0.62f, 0.56f), at(0.90f, 0.16f), at(0.58f, 0.92f))
            listOf(0 to 1, 1 to 2, 2 to 3, 2 to 4).forEach { (a, b) -> drawLine(faint, pts[a], pts[b], line * 0.8f, StrokeCap.Round) }
            pts.forEachIndexed { i, p -> star(p, s * if (i == 3 || i == 1) 0.085f else 0.06f) }
        }
        SpaceIcon.PLAYING -> {
            val c = at(0.5f, 0.5f)
            val ring = Size(s * 0.98f, s * 0.36f)
            val tl = Offset(c.x - ring.width / 2f, c.y - ring.height / 2f)
            rotate(-22f, c) { drawArc(tint.copy(alpha = 0.7f), 180f, 180f, false, tl, ring, style = Stroke(line)) }
            if (glow) drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.35f), Color.Transparent), center = c, radius = s * 0.5f), s * 0.5f, c)
            drawCircle(tint, s * 0.24f, c)
            rotate(-22f, c) { drawArc(tint, 0f, 180f, false, tl, ring, style = Stroke(line)) }
        }
        SpaceIcon.PLAYLISTS -> listOf(0.22f to 0.92f, 0.50f to 0.92f, 0.78f to 0.66f).forEach { (y, end) ->
            star(at(0.12f, y), s * 0.07f)
            textLine(y, 0.32f, end)
        }
        SpaceIcon.STATS -> {
            drawLine(tint.copy(alpha = 0.45f), at(0.06f, 0.90f), at(0.94f, 0.90f), line * 0.8f, StrokeCap.Round)
            listOf(0.20f to 0.58f, 0.50f to 0.34f, 0.80f to 0.12f).forEach { (x, top) ->
                drawLine(faint, at(x, 0.86f), at(x, top), line, StrokeCap.Round)
                star(at(x, top), s * 0.08f)
            }
        }
        SpaceIcon.SETTINGS -> {
            val c = at(0.5f, 0.5f)
            drawCircle(tint.copy(alpha = 0.8f), s * 0.28f, c, style = Stroke(line))
            for (k in 0 until 8) {
                val a = k * PI.toFloat() / 4f
                drawLine(tint, Offset(c.x + cos(a) * s * 0.38f, c.y + sin(a) * s * 0.38f), Offset(c.x + cos(a) * s * 0.47f, c.y + sin(a) * s * 0.47f), line, StrokeCap.Round)
            }
            drawCircle(tint, s * 0.07f, c)
            val m = (-50f) * PI.toFloat() / 180f
            star(Offset(c.x + cos(m) * s * 0.28f, c.y + sin(m) * s * 0.28f), s * 0.065f)
        }
        SpaceIcon.DISCS -> {
            // A sun with one orbit and its planet: the disc row.
            val c = at(0.5f, 0.5f)
            drawOval(faint, Offset(c.x - s * 0.46f, c.y - s * 0.22f), Size(s * 0.92f, s * 0.44f), style = Stroke(line * 0.9f))
            if (glow) drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.4f), Color.Transparent), center = c, radius = s * 0.36f), s * 0.36f, c)
            drawCircle(tint, s * 0.17f, c)
            drawCircle(Color.Black.copy(alpha = 0.55f), s * 0.05f, c)
            star(Offset(c.x + s * 0.40f, c.y - s * 0.11f), s * 0.07f)
        }
        SpaceIcon.QUEUE -> {
            // What's next: a falling line of stars, each with its song.
            val ys = listOf(0.18f, 0.50f, 0.82f)
            drawLine(faint, at(0.14f, ys[0]), at(0.14f, ys[2]), line * 0.7f, StrokeCap.Round)
            ys.forEachIndexed { i, y ->
                star(at(0.14f, y), s * (0.085f - i * 0.012f))
                textLine(y, 0.34f, if (i == 2) 0.70f else 0.92f)
            }
        }
        SpaceIcon.EQ -> listOf(0.18f to 0.62f, 0.50f to 0.30f, 0.82f to 0.52f).forEach { (x, knob) ->
            drawLine(faint, at(x, 0.10f), at(x, 0.90f), line, StrokeCap.Round)
            star(at(x, knob), s * 0.095f)
        }
        SpaceIcon.LYRICS -> {
            sparkle(at(0.78f, 0.24f), s * 0.20f)
            textLine(0.30f, 0.08f, 0.52f)
            textLine(0.56f, 0.08f, 0.92f)
            textLine(0.82f, 0.08f, 0.70f)
        }
        SpaceIcon.SHUFFLE -> {
            // Two crossing star paths.
            val a = Path().apply { moveTo(at(0.08f, 0.24f).x, at(0.08f, 0.24f).y); cubicTo(at(0.45f, 0.24f).x, at(0.45f, 0.24f).y, at(0.50f, 0.76f).x, at(0.50f, 0.76f).y, at(0.84f, 0.76f).x, at(0.84f, 0.76f).y) }
            val b = Path().apply { moveTo(at(0.08f, 0.76f).x, at(0.08f, 0.76f).y); cubicTo(at(0.45f, 0.76f).x, at(0.45f, 0.76f).y, at(0.50f, 0.24f).x, at(0.50f, 0.24f).y, at(0.84f, 0.24f).x, at(0.84f, 0.24f).y) }
            drawPath(a, tint.copy(alpha = 0.8f), style = Stroke(line, cap = StrokeCap.Round))
            drawPath(b, tint.copy(alpha = 0.8f), style = Stroke(line, cap = StrokeCap.Round))
            star(at(0.86f, 0.24f), s * 0.085f)
            star(at(0.86f, 0.76f), s * 0.085f)
        }
        SpaceIcon.REPEAT, SpaceIcon.REPEAT_ONE -> {
            // An orbit that comes round again, its moon riding it.
            val c = at(0.5f, 0.5f)
            drawOval(tint.copy(alpha = 0.8f), Offset(c.x - s * 0.42f, c.y - s * 0.30f), Size(s * 0.84f, s * 0.60f), style = Stroke(line))
            star(Offset(c.x + s * 0.30f, c.y - s * 0.21f), s * 0.09f)
            if (icon == SpaceIcon.REPEAT_ONE) {
                drawLine(tint, Offset(c.x, c.y - s * 0.13f), Offset(c.x, c.y + s * 0.13f), line, StrokeCap.Round)
                drawLine(tint, Offset(c.x, c.y - s * 0.13f), Offset(c.x - s * 0.07f, c.y - s * 0.06f), line, StrokeCap.Round)
            } else {
                drawCircle(tint.copy(alpha = 0.6f), s * 0.05f, c)
            }
        }
        SpaceIcon.LIKE, SpaceIcon.LIKED -> {
            // A five-pointed star: hollow, or lit when liked.
            val c = at(0.5f, 0.54f)
            val p = Path()
            for (k in 0 until 10) {
                val r = if (k % 2 == 0) s * 0.46f else s * 0.19f
                val a = -PI.toFloat() / 2f + k * PI.toFloat() / 5f
                val x = c.x + cos(a) * r; val y = c.y + sin(a) * r
                if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
            if (icon == SpaceIcon.LIKED) {
                drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.45f), Color.Transparent), center = c, radius = s * 0.62f), s * 0.62f, c)
                drawPath(p, tint)
            } else {
                drawPath(p, tint, style = Stroke(line, join = StrokeJoin.Round))
            }
        }
        SpaceIcon.PLAYLIST_ADD, SpaceIcon.PLAYLIST_ADDED -> {
            listOf(0.22f to 0.62f, 0.50f to 0.62f, 0.78f to 0.44f).forEach { (y, end) ->
                drawCircle(tint, s * 0.055f, at(0.08f, y))
                textLine(y, 0.24f, end)
            }
            if (icon == SpaceIcon.PLAYLIST_ADD) {
                sparkle(at(0.80f, 0.72f), s * 0.22f, fill = false)
            } else {
                val ck = Path().apply { moveTo(at(0.62f, 0.72f).x, at(0.62f, 0.72f).y); lineTo(at(0.74f, 0.84f).x, at(0.74f, 0.84f).y); lineTo(at(0.96f, 0.58f).x, at(0.96f, 0.58f).y) }
                drawPath(ck, tint, style = Stroke(line * 1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        SpaceIcon.DISMISS -> {
            val p = Path().apply { moveTo(at(0.18f, 0.38f).x, at(0.18f, 0.38f).y); lineTo(at(0.5f, 0.66f).x, at(0.5f, 0.66f).y); lineTo(at(0.82f, 0.38f).x, at(0.82f, 0.38f).y) }
            drawPath(p, tint, style = Stroke(line * 1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            star(at(0.5f, 0.18f), s * 0.06f)
        }
    }
}
