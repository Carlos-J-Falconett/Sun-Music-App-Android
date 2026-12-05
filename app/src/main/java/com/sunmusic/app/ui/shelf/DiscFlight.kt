package com.sunmusic.app.ui.shelf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.sunmusic.app.core.files.ArtworkCache
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.sin

/**
 * A disc on its way from the shelf to its album page. The shelf [launch]es it from where the disc
 * sits on screen, the album page marks where it lands with [discLandingSite], and
 * [DiscFlightOverlay], drawn above every screen, carries it between the two in one motion.
 */
@Stable
internal class DiscFlight {
    class Trip(val key: String, val seed: String, val artworkKey: String?, val from: Rect)

    var trip by mutableStateOf<Trip?>(null)
        private set
    internal var landing by mutableStateOf<LayoutCoordinates?>(null)

    fun launch(trip: Trip) {
        landing = null
        this.trip = trip
    }

    fun isCarrying(key: String) = trip?.key == key

    internal fun finish(trip: Trip) {
        if (this.trip === trip) {
            this.trip = null
            landing = null
        }
    }
}

internal val LocalDiscFlight = staticCompositionLocalOf { DiscFlight() }

/** Computes unrotated window bounds from [LayoutCoordinates] center and half-extents. */
internal fun LayoutCoordinates.unrotatedBoundsInWindow(): Rect? {
    if (!isAttached) return null
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    if (w <= 0f || h <= 0f) return null
    val center = localToWindow(Offset(w * 0.5f, h * 0.5f))
    val halfW = (localToWindow(Offset(w, h * 0.5f)) - center).getDistance()
    val halfH = (localToWindow(Offset(w * 0.5f, h)) - center).getDistance()
    if (halfW <= 0f || halfH <= 0f) return null
    return Rect(center.x - halfW, center.y - halfH, center.x + halfW, center.y + halfH)
}

/** Where a flying disc for [key] comes down; the disc here stays hidden until it has landed. */
@Composable
internal fun Modifier.discLandingSite(key: String): Modifier {
    val flight = LocalDiscFlight.current
    return this
        .onGloballyPositioned { if (flight.isCarrying(key)) flight.landing = it }
        .graphicsLayer { alpha = if (flight.isCarrying(key)) 0f else 1f }
}

private val FlightEasing = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
private val FlightBaseSize = 240.dp

@Composable
internal fun DiscFlightOverlay(flight: DiscFlight, artworkCache: ArtworkCache) {
    // Keep the full-size tracker mounted even when idle so origin is already known on Frame 1
    // in split-screen / multi-window layouts.
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInWindow() }
    ) {
        val trip = flight.trip ?: return@Box
        val travel = remember(trip) { Animatable(0f) }
        // Used only when nothing turns up to land on (an artist opened from the wallet, say)
        val fade = remember(trip) { Animatable(0f) }
        // Cache the last valid destination rect so detaching mid-flight never teleports back to trip.from
        val lastValidTo = remember(trip) { arrayOfNulls<Rect>(1) }
        LaunchedEffect(trip) {
            val site = withTimeoutOrNull(500) {
                snapshotFlow { flight.landing?.takeIf { it.isAttached } }.filterNotNull().first()
            }
            if (site != null) {
                site.unrotatedBoundsInWindow()?.let { lastValidTo[0] = it }
                travel.animateTo(1f, tween(560, easing = FlightEasing))
            } else {
                fade.animateTo(1f, tween(220))
            }
            flight.finish(trip)
        }

        val basePx = with(LocalDensity.current) { FlightBaseSize.toPx() }.coerceAtLeast(1f)
        Box(
            Modifier
                .size(FlightBaseSize)
                .graphicsLayer {
                    val p = travel.value
                    val liveTo = flight.landing?.unrotatedBoundsInWindow()
                    if (liveTo != null) {
                        lastValidTo[0] = liveTo
                    }
                    val to = liveTo ?: lastValidTo[0] ?: trip.from
                    val rect = lerp(trip.from, to, p)
                    // A slight lift at mid-flight, as if carried toward the viewer
                    val lift = 1f + 0.08f * sin(p * PI.toFloat()) + 0.35f * fade.value
                    val scale = ((rect.width * lift) / basePx).coerceAtLeast(0.001f)
                    val overlayOrigin = origin
                    translationX = rect.center.x - overlayOrigin.x - basePx * 0.5f
                    translationY = rect.center.y - overlayOrigin.y - basePx * 0.5f
                    scaleX = scale
                    scaleY = scale
                    alpha = 1f - fade.value
                }
        ) {
            PictureDisc(trip.seed, trip.artworkKey, artworkCache)
        }
    }
}
