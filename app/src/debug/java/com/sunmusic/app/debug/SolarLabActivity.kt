package com.sunmusic.app.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.ui.nowplaying.SolarFlareState
import com.sunmusic.app.ui.nowplaying.SolarPalette
import com.sunmusic.app.ui.nowplaying.SolarTuning
import com.sunmusic.app.ui.nowplaying.drawSolarFlares
import kotlin.math.exp
import kotlin.math.sin

/**
 * Debug-only lab for the Solar Flares visualizer: the same renderer as Now Playing, driven by a
 * scripted 16-second track (kicks, hi-hats, a melody, and a bass build-up that should make arcs grow
 * and burst), so it can be recorded and tuned on a device. Tunables can be overridden per launch:
 *   adb shell am start -n com.sunmusic.app/.debug.SolarLabActivity --ef burstAt 0.9 --ef arcRise 3
 */
class SolarLabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.extras?.let { x ->
            fun f(key: String, set: (Float) -> Unit) { if (x.containsKey(key)) set(x.getFloat(key)) }
            f("burstAt") { SolarTuning.burstAt = it }
            f("arcRise") { SolarTuning.arcRise = it }
            f("arcFall") { SolarTuning.arcFall = it }
            f("arcCooldown") { SolarTuning.arcCooldown = it }
            f("arcGain") { SolarTuning.arcGain = it }
            f("furLength") { SolarTuning.furLength = it }
            f("attack") { SolarTuning.attack = it }
            f("release") { SolarTuning.release = it }
        }
        // --es cover "#3A7BFF" previews the album-colour mode (flares a lighter shade); --es second overrides the flares
        fun color(key: String) = intent.getStringExtra(key)?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
        val surface = color("cover")?.let { SolarPalette.fromCover(it) } ?: SolarPalette.Sun
        val flares = color("second")?.let { SolarPalette.fromCover(it) }
            ?: color("cover")?.let { SolarPalette.flaresForCover(it) } ?: surface
        setContent { SolarLab(surface, flares) }
    }
}

/** The scripted track: analyzer-like levels (background around 0.35, peaks up to ~0.95). */
private object LabTrack {
    const val LENGTH = 16f

    fun fill(levels: FloatArray, time: Float) {
        val t = time % LENGTH
        val beat = t % 0.5f
        val kick = exp(-beat * 10f)
        val hat = exp(-((t + 0.25f) % 0.5f) * 28f)
        // Bass build: swells from 4 s to 7 s and holds to 8.5 s (should burst), again from 11 s to 13.5 s
        val build = when {
            t in 4f..8.5f -> ((t - 4f) / 3f).coerceIn(0f, 1f)
            t in 11f..13.5f -> ((t - 11f) / 2f).coerceIn(0f, 1f)
            else -> 0f
        }
        // Melody: a note every 0.5 s in a different mid band
        val note = (t / 0.5f).toInt()
        val noteBand = 11 + (note * 5) % 11
        val noteEnv = exp(-beat * 3f)
        for (b in 0 until 32) {
            var v = 0.35f + 0.03f * sin(time * 9f + b * 1.3f)
            if (b < 6) v += 0.55f * kick * (1f - b / 8f)
            if (b < 10) v += 0.6f * build
            if (b in 11..21) v += 0.15f * build + if (b == noteBand || b == noteBand + 1) 0.55f * noteEnv else 0f
            if (b >= 22) v += 0.45f * hat * (0.6f + 0.4f * sin(b.toFloat()))
            v = v.coerceIn(0f, 1f)
            levels[b] = v
            levels[63 - b] = v
        }
    }
}

@androidx.compose.runtime.Composable
private fun SolarLab(palette: SolarPalette, flarePalette: SolarPalette) {
    val state = remember { SolarFlareState() }
    val levels = remember { FloatArray(64) }
    var clock by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { n ->
                clock = (n - start) / 1_000_000_000f
                LabTrack.fill(levels, clock)
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Same proportions as Now Playing on a phone: a ~252 dp disc, 10 dp gap, 58 dp of flare reach.
        Canvas(Modifier.size(388.dp).align(Alignment.Center)) {
            val ring = size.minDimension / 2f - 58.dp.toPx()
            val disc = ring - 10.dp.toPx()
            drawCircle(
                Brush.radialGradient(listOf(Color(0xFF3A3F55), Color(0xFF1A1C26)), center = center, radius = disc),
                disc, center
            )
            drawSolarFlares(state, levels, 1f, center, ring, clock, reducedMotion = false, palette = palette, flarePalette = flarePalette)
        }
        val t = clock % LabTrack.LENGTH
        Text(
            "Solar Lab  t=${"%.1f".format(t)}s  bursts=${state.bursts}  ${if (t in 4f..8.5f || t in 11f..13.5f) "BASS BUILD" else ""}",
            color = Color.White, fontSize = 13.sp,
            modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
        )
    }
}
