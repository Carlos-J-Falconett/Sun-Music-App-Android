package com.sunmusic.app.ui.shelf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** How far the free edge runs ahead of the binding as a leaf turns; 0 would be a rigid flat panel. */
private const val LeafBend = 0.42f
private const val LeafStrips = 28

/**
 * A leaf turning around a binding at [spine] (x within this composable), drawn as a curl rather
 * than a rigid panel: the free edge leads, the part by the binding follows, and each sliver is
 * foreshortened and shaded for its angle. [front] is the side facing up before the turn, [back]
 * the side facing up once it lands on the other side. [fromRight] means the leaf starts on the
 * right of the binding and turns over to the left.
 *
 * Both sides are composed once into graphics layers; each frame reads [progress] inside draw phase
 * only and replays the layers in slivers.
 */
@Composable
internal fun BendingLeaf(
    progress: () -> Float,
    fromRight: Boolean,
    spine: Dp,
    leafWidth: Dp,
    leafHeight: Dp,
    front: @Composable () -> Unit,
    back: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 6.dp
) {
    val frontLayer = rememberGraphicsLayer()
    val backLayer = rememberGraphicsLayer()
    Box(modifier = modifier) {
        // The two sides, laid out where they belong but recorded instead of drawn
        Box(
            Modifier
                .offset(x = if (fromRight) spine else spine - leafWidth)
                .width(leafWidth)
                .height(leafHeight)
                .drawWithContent {
                    if (size.width >= 1f && size.height >= 1f) {
                        frontLayer.record { this@drawWithContent.drawContent() }
                    }
                }
        ) { front() }
        Box(
            Modifier
                .offset(x = if (fromRight) spine - leafWidth else spine)
                .width(leafWidth)
                .height(leafHeight)
                .drawWithContent {
                    if (size.width >= 1f && size.height >= 1f) {
                        backLayer.record { this@drawWithContent.drawContent() }
                    }
                }
        ) { back() }

        Box(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val w = leafWidth.toPx()
                    val h = leafHeight.toPx()
                    if (w <= 1f || h <= 1f || size.width <= 1f || size.height <= 1f) {
                        return@drawWithCache onDrawBehind {}
                    }
                    val spinePx = spine.toPx()
                    val strip = w / LeafStrips
                    val cornerPx = cornerRadius.toPx().coerceIn(0f, minOf(w * 0.5f, h * 0.5f))
                    val pageClip = Path().apply {
                        addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(cornerPx)))
                    }
                    val shadowPad = 28f * density

                    onDrawBehind {
                        val q = progress().coerceIn(0f, 1f)
                        val s = if (fromRight) 1f else -1f
                        fun theta(u: Float): Float =
                            PI.toFloat() * (q * (1f + LeafBend) - LeafBend * (1f - u / w)).coerceIn(0f, 1f)

                        // Where the leaf's free edge is, to size the shadow it throws on the page beneath
                        var reach = 0f
                        for (i in 0 until LeafStrips) reach += strip * cos(theta((i + 0.5f) * strip))
                        val lift = sin(q * PI.toFloat())
                        if (lift > 0.01f) {
                            val edge = (spinePx + s * (if (reach >= 0f) reach + shadowPad else reach - shadowPad))
                                .coerceIn(0f, size.width)
                            val shadowW = abs(edge - spinePx)
                            if (shadowW > 1f) {
                                drawRect(
                                    Brush.horizontalGradient(
                                        listOf(Color.Black.copy(alpha = 0.32f * lift), Color.Transparent),
                                        startX = spinePx,
                                        endX = edge
                                    ),
                                    topLeft = Offset(minOf(spinePx, edge), 0f),
                                    size = Size(shadowW, h)
                                )
                            }
                        }

                        var x0 = 0f
                        for (i in 0 until LeafStrips) {
                            val u0 = i * strip
                            val u1 = u0 + strip
                            val th = theta(u0 + strip * 0.5f)
                            val c = cos(th)
                            // Parts of the leaf lifted toward the viewer look a touch taller
                            val sy = 1f + 0.06f * sin(th)
                            val facingFront = c >= 0f
                            val k = abs(c).coerceAtLeast(0.002f)
                            val isRightSideLayer = (facingFront && fromRight) || (!facingFront && !fromRight)
                            val clipL: Float
                            val clipR: Float
                            val tx: Float
                            if (isRightSideLayer) {
                                clipL = u0
                                clipR = u1
                                tx = if (facingFront) spinePx + x0 - u0 * k else spinePx - x0 - u0 * k
                            } else {
                                clipL = w - u1
                                clipR = w - u0
                                tx = if (facingFront) spinePx - x0 - (w - u0) * k else spinePx + x0 - (w - u0) * k
                            }
                            // Scale overlap inversely with k so slivers keep steady sub-pixel seam coverage at steep angles
                            val pad = (0.6f / k).coerceAtMost(strip * 0.5f)
                            val stripL = (clipL - pad).coerceAtLeast(0f)
                            val stripR = (clipR + pad).coerceAtMost(w)

                            translate(left = tx) {
                                scale(scaleX = k, scaleY = sy, pivot = Offset(0f, h * 0.5f)) {
                                    clipRect(left = stripL, top = 0f, right = stripR, bottom = h) {
                                        drawLayer(if (facingFront) frontLayer else backLayer)
                                        val shade = if (facingFront) (1f - c) * 0.38f else (1f - k) * 0.32f
                                        // Specular catch around ~45° on both front and back sides of the curl
                                        val gleam = abs(sin(2f * th)).let { it * it * it } * 0.1f
                                        if ((shade > 0.005f || gleam > 0.005f) && stripR > stripL) {
                                            clipPath(pageClip) {
                                                if (shade > 0.005f) {
                                                    drawRect(
                                                        Color.Black.copy(alpha = shade),
                                                        topLeft = Offset(stripL, 0f),
                                                        size = Size(stripR - stripL, h)
                                                    )
                                                }
                                                if (gleam > 0.005f) {
                                                    drawRect(
                                                        Color.White.copy(alpha = gleam),
                                                        topLeft = Offset(stripL, 0f),
                                                        size = Size(stripR - stripL, h)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            x0 += strip * c
                        }
                    }
                }
        )
    }
}
