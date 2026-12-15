package com.sunmusic.app.ui.constellation

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.model.SpaceCollectionStyle
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal object ScienceBookColors {
    val pageCenter = Color(0xFF0C1220)
    val pageMid = Color(0xFF070B14)
    val pageEdge = Color(0xFF04060B)
    val plateBg = Color(0xCC080C16)
    val ledgerBg = Color(0xE6090D16)
    val ruleFaint = Color.White.copy(alpha = 0.09f)
    val ruleStrong = Color.White.copy(alpha = 0.16f)
    val goldRule = SpaceTheme.accent.copy(alpha = 0.34f)
    val goldLabel = SpaceTheme.accent.copy(alpha = 0.86f)
    val inkMuted = Color(0xFF9EA6B8)
}

internal data class SpecimenInfo(
    val figureTag: String,
    val classification: String,
    val calloutTopLeft: String,
    val calloutBottomRight: String,
    val scaleLegend: String,
    val fieldNote: String,
    val entriesHeader: String
)

/**
 * Dark-sky astronomical science book / observatory star-atlas background.
 * Draws a fine celestial coordinate grid, fiducial alignment crosses, faint astronomical diagram
 * watermarks (graduated compass arc + Keplerian orbit), subtle star stipple, and a double-ruled
 * book-plate margin frame. Scrolls smoothly with nested scrollable content without recomposing.
 */
@Composable
internal fun ScienceBookBackground(
    modifier: Modifier = Modifier,
    underStatusBar: Boolean = true,
    scrollParallax: Float = 0.25f,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val topPad = if (underStatusBar) WindowInsets.statusBars.getTop(density) else 0
    var scrolled by remember { mutableFloatStateOf(0f) }
    val scrollWatcher = remember(scrollParallax) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (scrollParallax != 0f && consumed.y != 0f) {
                    scrolled = (scrolled - consumed.y).coerceAtLeast(0f)
                }
                return Offset.Zero
            }
        }
    }
    val stars = remember {
        val rnd = Random(0x5C1E4CEBL)
        List(75) {
            Triple(rnd.nextFloat(), rnd.nextFloat(), 0.5f + rnd.nextFloat() * 1.1f)
        }
    }
    val marginPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.MONOSPACE
        }
    }

    Box(
        modifier
            .background(ScienceBookColors.pageEdge)
            .nestedScroll(scrollWatcher)
    ) {
        Canvas(
            Modifier
                .layout { measurable, constraints ->
                    val w = constraints.maxWidth
                    val h = constraints.maxHeight
                    val p = measurable.measure(Constraints.fixed(w, h + topPad))
                    layout(w, h) { p.place(0, -topPad) }
                }
                .clipToBounds()
        ) {
            val w = size.width
            val h = size.height
            val center = Offset(w * 0.5f, h * 0.38f)

            // 1. Illuminated observatory chart paper radial gradient
            drawRect(
                Brush.radialGradient(
                    0f to ScienceBookColors.pageCenter,
                    0.55f to ScienceBookColors.pageMid,
                    1f to ScienceBookColors.pageEdge,
                    center = center,
                    radius = maxOf(w, h) * 0.85f
                )
            )

            val majorStep = 88.dp.toPx()
            val minorStep = majorStep / 4f
            val shiftY = (scrolled * scrollParallax) % majorStep
            val minorShiftY = (scrolled * scrollParallax) % minorStep
            val hairline = 0.75.dp.toPx()

            // 2. Fine celestial chart graph grid
            val minorColor = Color.White.copy(alpha = 0.022f)
            val majorColor = Color.White.copy(alpha = 0.058f)
            val crossColor = SpaceTheme.accent.copy(alpha = 0.14f)

            var x = 0f
            while (x < w) {
                drawLine(minorColor, Offset(x, 0f), Offset(x, h), hairline)
                x += minorStep
            }
            var y = -minorShiftY
            while (y < h) {
                drawLine(minorColor, Offset(0f, y), Offset(w, y), hairline)
                y += minorStep
            }

            var mx = majorStep * 0.5f
            while (mx < w) {
                drawLine(majorColor, Offset(mx, 0f), Offset(mx, h), hairline)
                mx += majorStep
            }
            var my = majorStep * 0.5f - shiftY
            var rowIdx = 0
            marginPaint.textSize = 8.sp.toPx()
            marginPaint.color = Color.White.copy(alpha = 0.14f).toArgb()
            while (my < h) {
                if (my >= 0f) {
                    drawLine(majorColor, Offset(0f, my), Offset(w, my), hairline)
                    // Fiducial '+' alignment crosses at major intersections
                    val crossArm = 3.5.dp.toPx()
                    var cx = majorStep * 0.5f
                    while (cx < w) {
                        drawLine(crossColor, Offset(cx - crossArm, my), Offset(cx + crossArm, my), hairline)
                        drawLine(crossColor, Offset(cx, my - crossArm), Offset(cx, my + crossArm), hairline)
                        cx += majorStep
                    }
                    // Faint right-margin declination ticks (+30°, +15°, 0°, ...)
                    if (my > topPad + 48.dp.toPx() && my < h - 32.dp.toPx()) {
                        val deg = 45 - (rowIdx * 15) % 90
                        val sign = if (deg > 0) "+" else ""
                        drawIntoCanvas {
                            it.nativeCanvas.drawText("$sign${deg}°", w - 14.dp.toPx(), my - 3.dp.toPx(), marginPaint)
                        }
                    }
                }
                my += majorStep
                rowIdx++
            }

            // 3. Faint astronomical textbook diagram watermarks
            val watermarkColor = Color.White.copy(alpha = 0.05f)
            val watermarkGold = SpaceTheme.accent.copy(alpha = 0.075f)
            val arcR = minOf(w, h) * 0.44f
            val arcCenter = Offset(w * 0.92f, topPad + h * 0.14f)
            drawCircle(watermarkColor, arcR, arcCenter, style = Stroke(width = hairline * 1.4f))
            drawCircle(
                watermarkGold,
                arcR * 0.84f,
                arcCenter,
                style = Stroke(width = hairline, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())))
            )
            // Protractor degree ticks around upper-right celestial arc
            for (d in 105..255 step 10) {
                val rad = Math.toRadians(d.toDouble()).toFloat()
                val major = d % 30 == 0
                val r0 = arcR * (if (major) 0.90f else 0.94f)
                drawLine(
                    if (major) watermarkGold else watermarkColor,
                    Offset(arcCenter.x + cos(rad) * r0, arcCenter.y + sin(rad) * r0),
                    Offset(arcCenter.x + cos(rad) * arcR, arcCenter.y + sin(rad) * arcR),
                    hairline
                )
            }

            // Lower-left faint Keplerian orbital diagram watermark
            val orbCenter = Offset(w * 0.14f, h * 0.82f)
            val orbRx = minOf(w, h) * 0.34f
            val orbRy = orbRx * 0.48f
            rotate(-24f, pivot = orbCenter) {
                drawOval(
                    watermarkColor,
                    topLeft = Offset(orbCenter.x - orbRx, orbCenter.y - orbRy),
                    size = Size(orbRx * 2f, orbRy * 2f),
                    style = Stroke(width = hairline * 1.2f)
                )
                drawLine(watermarkColor, Offset(orbCenter.x - orbRx * 1.12f, orbCenter.y), Offset(orbCenter.x + orbRx * 1.12f, orbCenter.y), hairline)
                drawLine(watermarkColor, Offset(orbCenter.x, orbCenter.y - orbRy * 1.2f), Offset(orbCenter.x, orbCenter.y + orbRy * 1.2f), hairline)
                // Focus star dot
                drawCircle(watermarkGold, 2.5.dp.toPx(), Offset(orbCenter.x - orbRx * 0.45f, orbCenter.y))
            }

            // 4. Delicate pinprick star stipple across the dark chart
            stars.forEach { (sx, sy, sr) ->
                val py = ((sy * h - scrolled * (scrollParallax * 0.5f)) % h + h) % h
                drawCircle(Color.White.copy(alpha = 0.24f), sr.dp.toPx(), Offset(sx * w, py))
            }

            // 5. Double-ruled observatory atlas page border + corner registration brackets
            val outer = 6.dp.toPx()
            val inner = 10.dp.toPx()
            val frameTop = topPad + outer
            val frameH = (h - frameTop - outer).coerceAtLeast(0f)
            val frameW = (w - outer * 2f).coerceAtLeast(0f)
            drawRect(Color.White.copy(alpha = 0.08f), Offset(outer, frameTop), Size(frameW, frameH), style = Stroke(width = hairline))
            drawRect(SpaceTheme.accent.copy(alpha = 0.10f), Offset(inner, topPad + inner), Size((w - inner * 2f).coerceAtLeast(0f), (h - topPad - inner * 2f).coerceAtLeast(0f)), style = Stroke(width = hairline))
        }
        content()
    }
}

/**
 * Framed astronomical textbook specimen plate around the hero visual, with corner brackets,
 * two technical callout leader labels, and a graduated scale ruler along the bottom.
 */
@Composable
internal fun SpecimenFigureFrame(
    info: SpecimenInfo,
    visualSize: Dp,
    modifier: Modifier = Modifier,
    visual: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .clip(shape)
            .background(ScienceBookColors.plateBg)
            .border(1.dp, ScienceBookColors.ruleStrong, shape)
    ) {
        // Technical frame markings, leader lines, corner brackets & scale ruler
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val thin = 1.dp.toPx()
            val bracket = 12.dp.toPx()
            val pad = 8.dp.toPx()
            val gold = SpaceTheme.accent.copy(alpha = 0.65f)

            // Corner L-brackets
            drawLine(gold, Offset(pad, pad), Offset(pad + bracket, pad), thin * 1.2f)
            drawLine(gold, Offset(pad, pad), Offset(pad, pad + bracket), thin * 1.2f)
            drawLine(gold, Offset(w - pad, pad), Offset(w - pad - bracket, pad), thin * 1.2f)
            drawLine(gold, Offset(w - pad, pad), Offset(w - pad, pad + bracket), thin * 1.2f)
            drawLine(gold, Offset(pad, h - pad), Offset(pad + bracket, h - pad), thin * 1.2f)
            drawLine(gold, Offset(pad, h - pad), Offset(pad, h - pad - bracket), thin * 1.2f)
            drawLine(gold, Offset(w - pad, h - pad), Offset(w - pad - bracket, h - pad), thin * 1.2f)
            drawLine(gold, Offset(w - pad, h - pad), Offset(w - pad, h - pad - bracket), thin * 1.2f)

            // Subtle optical crosshair axes behind the specimen
            val cx = w / 2f
            val cy = h * 0.47f
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))
            drawLine(Color.White.copy(alpha = 0.08f), Offset(pad * 2, cy), Offset(w - pad * 2, cy), thin * 0.8f, pathEffect = dash)
            drawLine(Color.White.copy(alpha = 0.08f), Offset(cx, pad * 3.5f), Offset(cx, h - pad * 4.5f), thin * 0.8f, pathEffect = dash)

            // Top-left technical callout leader pointing inward toward specimen
            val tlStart = Offset(pad + 10.dp.toPx(), pad + 26.dp.toPx())
            val tlKnee = Offset(w * 0.28f, pad + 26.dp.toPx())
            val tlTip = Offset(w * 0.36f, cy - visualSize.toPx() * 0.24f)
            drawLine(gold.copy(alpha = 0.55f), tlStart, tlKnee, thin * 0.9f)
            drawLine(gold.copy(alpha = 0.55f), tlKnee, tlTip, thin * 0.9f)
            drawCircle(SpaceTheme.accent, 2.2.dp.toPx(), tlTip)

            // Bottom-right technical callout leader pointing inward toward specimen
            val brStart = Offset(w - pad - 10.dp.toPx(), h - pad - 34.dp.toPx())
            val brKnee = Offset(w * 0.72f, h - pad - 34.dp.toPx())
            val brTip = Offset(w * 0.64f, cy + visualSize.toPx() * 0.22f)
            drawLine(gold.copy(alpha = 0.55f), brStart, brKnee, thin * 0.9f)
            drawLine(gold.copy(alpha = 0.55f), brKnee, brTip, thin * 0.9f)
            drawCircle(SpaceTheme.accent, 2.2.dp.toPx(), brTip)

            // Bottom graduated scale ruler
            val rulerY = h - pad - 10.dp.toPx()
            val rulerL = pad + 14.dp.toPx()
            val rulerR = w * 0.44f
            drawLine(Color.White.copy(alpha = 0.24f), Offset(rulerL, rulerY), Offset(rulerR, rulerY), thin * 0.9f)
            val ticks = 8
            for (i in 0..ticks) {
                val tx = rulerL + (rulerR - rulerL) * (i / ticks.toFloat())
                val th = if (i % 4 == 0) 5.dp.toPx() else 2.5.dp.toPx()
                drawLine(Color.White.copy(alpha = if (i % 4 == 0) 0.42f else 0.22f), Offset(tx, rulerY - th), Offset(tx, rulerY), thin * 0.85f, cap = StrokeCap.Round)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top callout row: left specimen annotation + right figure number
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    info.calloutTopLeft,
                    style = SpaceTheme.monoLabel.copy(fontSize = 9.sp, letterSpacing = 0.12.sp, color = ScienceBookColors.goldLabel)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    info.figureTag,
                    style = SpaceTheme.monoLabel.copy(fontSize = 9.5.sp, letterSpacing = 0.12.sp, color = ScienceBookColors.inkMuted)
                )
            }

            Box(
                modifier = Modifier
                    .padding(vertical = 8.dp)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                visual()
            }

            // Bottom callout row: right callout label above scale legend
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    info.scaleLegend,
                    style = SpaceTheme.monoLabel.copy(fontSize = 8.5.sp, letterSpacing = 0.08.sp, color = ScienceBookColors.inkMuted.copy(alpha = 0.8f)),
                    modifier = Modifier.padding(top = 6.dp)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    info.calloutBottomRight,
                    style = SpaceTheme.monoLabel.copy(fontSize = 9.sp, letterSpacing = 0.12.sp, color = ScienceBookColors.goldLabel),
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }
        }
    }
}

/** Formats chapter titles and specimen metadata for the Astronomy Science Book view. */
internal fun scienceBookChapterTitle(sectionName: String): Pair<String, String> = when (sectionName) {
    "PLAYLISTS" -> "CHAPTER I · TELESCOPIC SURVEYS" to "PLATES"
    "GENRES" -> "CHAPTER II · STELLAR CLASSIFICATION" to "SPECIMENS"
    "LANGUAGES" -> "CHAPTER III · INTERSTELLAR ARCHIVES" to "RECORDS"
    else -> sectionName to "ITEMS"
}

internal fun scienceBookFigureTag(kind: PlanetKind, catalogIndex: Int): String {
    val chapter = when (kind) {
        PlanetKind.PLAYLIST, PlanetKind.FAVORITES -> 1
        PlanetKind.GENRE -> 2
        PlanetKind.LANGUAGE -> 3
    }
    return "FIG. $chapter.${catalogIndex.coerceAtLeast(1).toString().padStart(2, '0')}"
}

internal fun resolveSpecimenInfo(
    item: PlanetItem,
    style: SpaceCollectionStyle,
    catalogIndex: Int
): SpecimenInfo {
    val fig = scienceBookFigureTag(item.kind, catalogIndex)
    val count = item.tracks.size
    val songWord = if (count == 1) "recording" else "recordings"

    if (item.kind == PlanetKind.PLAYLIST || item.kind == PlanetKind.FAVORITES) {
        return when (style) {
            SpaceCollectionStyle.STELLAR_OBSERVATORY -> SpecimenInfo(
                figureTag = fig,
                classification = "OPTICAL TELESCOPE SURVEY",
                calloutTopLeft = "APERTURE LENS",
                calloutBottomRight = "FOCAL RETICLE",
                scaleLegend = "f/8 · DEEP FIELD",
                fieldNote = "Curated deep-field aperture gathering $count stellar $songWord within a single optical survey.",
                entriesHeader = "SURVEY OBSERVATIONS"
            )
            SpaceCollectionStyle.PLANETS -> SpecimenInfo(
                figureTag = fig,
                classification = "GAS GIANT WORLD",
                calloutTopLeft = "CLOUD BANDS",
                calloutBottomRight = "ATMOSPHERE",
                scaleLegend = "11 R⊕ · ORBIT",
                fieldNote = "Banded planetary world gathering $count chosen $songWord in steady atmospheric drift.",
                entriesHeader = "PLANETARY LOG"
            )
        }
    }

    if (item.kind == PlanetKind.LANGUAGE) {
        return when (style) {
            SpaceCollectionStyle.STELLAR_OBSERVATORY -> SpecimenInfo(
                figureTag = fig,
                classification = "VOYAGER INTERSTELLAR RECORD",
                calloutTopLeft = "PULSAR MAP",
                calloutBottomRight = "GOLD GROOVES",
                scaleLegend = "16⅔ RPM · ${item.title.uppercase()}",
                fieldNote = "Gold-plated copper phonograph carrying $count ${item.title} voice transmissions across interstellar space.",
                entriesHeader = "RECORDED TRANSMISSIONS"
            )
            SpaceCollectionStyle.PLANETS -> SpecimenInfo(
                figureTag = fig,
                classification = "TERRESTRIAL WORLD · ${item.title.uppercase()}",
                calloutTopLeft = "CONTINENTS",
                calloutBottomRight = "CRATER BASIN",
                scaleLegend = "1.0 R⊕ · ROCKY",
                fieldNote = "Terrestrial world cataloging $count ${item.title} $songWord across its charted continents.",
                entriesHeader = "ARCHIVED ENTRIES"
            )
        }
    }

    // GENRE: tailored to the exact parent stellar object + subgenre variant!
    val spec = resolveGenreVisualSpec(item.title, item.seed)
    return when (spec.obj) {
        GenreStellarObject.ASTEROID -> when (spec.variant) {
            SubgenreVariant.VARIANT_A -> SpecimenInfo(
                fig, "VOLCANIC BASALT ASTEROID", "MAGMA FISSURES", "BASALT CRUST", "12 km · M-TYPE",
                "Fractured iron-basalt planetoid glowing with incandescent thermal rifts across its surface.",
                "MINERAL & SPECTRAL NOTES"
            )
            SubgenreVariant.VARIANT_B -> SpecimenInfo(
                fig, "CRYSTALLINE MINERAL ASTEROID", "PRISM SHARDS", "CRYSTAL VEINS", "8.4 km · S-TYPE",
                "Faceted rocky minor body threaded with iridescent mineral veins that refract starlight.",
                "MINERAL & SPECTRAL NOTES"
            )
            SubgenreVariant.VARIANT_C -> SpecimenInfo(
                fig, "BINARY ASTEROID SYSTEM", "MOONLET ORBIT", "DUST RING", "18 km · BINARY",
                "A primary rocky asteroid locked in slow gravitational orbit with a tumbling companion moonlet.",
                "ORBITAL OBSERVATIONS"
            )
            SubgenreVariant.BASE -> SpecimenInfo(
                fig, "SILICATE BELT ASTEROID", "IMPACT CRATERS", "DEBRIS BELT", "14 km · C-TYPE",
                "Dense rocky minor body tumbling through the main belt, scarred by ancient impact basins.",
                "GEOLOGICAL OBSERVATIONS"
            )
        }
        GenreStellarObject.METEORS -> when (spec.variant) {
            SubgenreVariant.VARIANT_A -> SpecimenInfo(
                fig, "DEEP-VOID BOLIDE", "PLASMA WAKE", "OBSIDIAN CORE", "68 km/s · ENTRY",
                "A solitary dark-cored fireball trailing a cold violet-blue atmospheric shock corona.",
                "TRAJECTORY LOG"
            )
            SubgenreVariant.VARIANT_B -> SpecimenInfo(
                fig, "HYPERVELOCITY METEOR SWARM", "SHOCK FRONT", "EMBER SPRAY", "72 km/s · ZENITH",
                "Dense multi-body meteor barrage streaking downward in a blazing cascade of ablated sparks.",
                "TRAJECTORY LOG"
            )
            SubgenreVariant.VARIANT_C -> SpecimenInfo(
                fig, "AIRBURST FRAGMENTING METEOR", "SHOCK RING", "SPLIT TRAILS", "54 km/s · BURST",
                "A high-energy bolide fracturing mid-flight into diverging incandescent metallic trails.",
                "TRAJECTORY LOG"
            )
            SubgenreVariant.BASE -> SpecimenInfo(
                fig, "IRON-NICKEL METEOR SHOWER", "IONIZED TRAIL", "BOLIDE CORE", "61 km/s · RADIANT",
                "High-velocity metallic fragments igniting across the dark sky in luminous plasma streaks.",
                "TRAJECTORY LOG"
            )
        }
        GenreStellarObject.SUPERNOVA -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "ELECTRIC SHOCKWAVE SUPERNOVA"
                SubgenreVariant.VARIANT_B -> "LUMINOUS HALO NOVA"
                SubgenreVariant.VARIANT_C -> "SPARKLE-CLUSTER SUPERNOVA"
                SubgenreVariant.BASE -> "TYPE-II SUPERNOVA"
            },
            "SHOCK SHELL", "DIFFRACTION SPIKES", "1.4 M☉ · PEAK",
            "Cataclysmic stellar outburst radiating brilliant concentric plasma shells across the galaxy.",
            "PHOTOMETRIC ENTRIES"
        )
        GenreStellarObject.PULSAR -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "HARMONIC PULSE-RING PULSAR"
                SubgenreVariant.VARIANT_B -> "HYPER-BEAM NEUTRON PULSAR"
                SubgenreVariant.VARIANT_C -> "DUAL-TONE HORIZON PULSAR"
                SubgenreVariant.BASE -> "MAGNETIZED NEUTRON PULSAR"
            },
            "POLAR BEAM", "DIPOLE FIELD", "1.4 ms · PERIOD",
            "Rapidly spinning magnetized neutron star sweeping twin relativistic light beams through space.",
            "TIMING PULSES"
        )
        GenreStellarObject.BLACK_HOLE -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "RELATIVISTIC JET BLACK HOLE"
                SubgenreVariant.VARIANT_B -> "EINSTEIN-LENS SINGULARITY"
                SubgenreVariant.VARIANT_C -> "SEGMENTED-DISC BLACK HOLE"
                SubgenreVariant.BASE -> "ACCRETION BLACK HOLE"
            },
            "PHOTON RING", "ACCRETION DISC", "4.3×10⁶ M☉ · Rs",
            "Gravitational singularity encircled by a superheated luminous disc bending starlight around its rim.",
            "EVENT HORIZON LOG"
        )
        GenreStellarObject.NEBULA -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "PLANETARY RING NEBULA"
                SubgenreVariant.VARIANT_B -> "INTERSTELLAR DUST PILLARS"
                SubgenreVariant.VARIANT_C -> "BIPOLAR BUTTERFLY NEBULA"
                SubgenreVariant.BASE -> "DIFFUSE EMISSION NEBULA"
            },
            "IONIZED GAS", "DUST FILAMENTS", "12 ly · H-II",
            "Vast luminous cloud of ionized interstellar gas and starlight nurturing quiet young stars.",
            "SPECTROSCOPIC NOTES"
        )
        GenreStellarObject.SPIRAL_GALAXY -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "BARRED SPIRAL GALAXY"
                SubgenreVariant.VARIANT_B -> "FACE-ON WHIRLPOOL GALAXY"
                SubgenreVariant.VARIANT_C -> "EDGE-ON SOMBRERO GALAXY"
                SubgenreVariant.BASE -> "GRAND-DESIGN SPIRAL GALAXY"
            },
            "SPIRAL ARMS", "GALACTIC BULGE", "105 kly · Sb",
            "Sweeping stellar metropolis of billions of stars winding gracefully around a golden nucleus.",
            "GALACTIC CATALOG"
        )
        GenreStellarObject.COMET -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "TWIN PERIODIC COMETS"
                SubgenreVariant.VARIANT_B -> "BROAD-FAN DUST COMET"
                else -> "LONG-PERIOD ICY COMET"
            },
            "IONIZED TAIL", "ICY COMA", "0.8 AU · PERIHELION",
            "Sun-grazing icy wanderer unfurling a straight blue ion stream alongside a shimmering dust tail.",
            "EPHEMERIS NOTES"
        )
        GenreStellarObject.CRESCENT_MOON -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "SAPPHIRE BLUE CRESCENT"
                SubgenreVariant.VARIANT_B -> "HARVEST GIBBOUS MOON"
                else -> "WAXING CRESCENT MOON"
            },
            "TERMINATOR LIMB", "EARTHSHINE", "384,400 km · PHASE",
            "Sculpted lunar phase bathed in quiet starlight with subtle mare basins along the lit terminator.",
            "LUNAR OBSERVATIONS"
        )
        GenreStellarObject.BINARY_STARS -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "TRINARY STAR SYSTEM"
                SubgenreVariant.VARIANT_B -> "HARMONIC TWIN STARS"
                else -> "ORBITING BINARY STARS"
            },
            "TIDAL BRIDGE", "BARYCENTER", "0.4 AU · ORBIT",
            "Contrasting companion stars locked in a rhythmic gravitational dance linked by glowing plasma.",
            "ORBITAL MEASUREMENTS"
        )
        GenreStellarObject.SOLAR_FLARE -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "CORONAL STREAMER STAR"
                SubgenreVariant.VARIANT_B -> "AURORAL CORONA STAR"
                SubgenreVariant.VARIANT_C -> "CRIMSON RED-GIANT STAR"
                SubgenreVariant.BASE -> "ACTIVE SOLAR FLARE STAR"
            },
            "PROMINENCE ARC", "PHOTOSPHERE", "5,800 K · G2V",
            "Radiant golden star erupting with sweeping magnetic prominence loops and warm coronal heat.",
            "SOLAR ACTIVITY LOG"
        )
        GenreStellarObject.CONSTELLATION -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "HORIZON CONSTELLATION"
                SubgenreVariant.VARIANT_B -> "STELLAR CROWN ASTERISM"
                else -> "CELESTIAL CONSTELLATION"
            },
            "PRIMARY STAR", "ASTERISM LINES", "MAG +1.2 · SKY",
            "Familiar starlight pattern etched across the night sky, guiding travelers by warm golden beacons.",
            "STAR CHART NOTES"
        )
        GenreStellarObject.QUASAR -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "CRACKLE-JET QUASAR"
                SubgenreVariant.VARIANT_B -> "VORTEX-CORE QUASAR"
                SubgenreVariant.VARIANT_C -> "CROSS-JET PRISM QUASAR"
                SubgenreVariant.BASE -> "ACTIVE GALACTIC QUASAR"
            },
            "ENERGY JET", "SHOCK ORBITS", "z = 2.4 · AGN",
            "Fiercely luminous active galactic nucleus blasting skewed relativistic jets across deep space.",
            "HIGH-ENERGY LOG"
        )
        GenreStellarObject.RINGED_ICE_WORLD -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "DUAL-TILT NEON ICE WORLD"
                SubgenreVariant.VARIANT_B -> "DIAMOND-GLINT RING WORLD"
                else -> "SATURNIAN ICE-RING WORLD"
            },
            "ICE RINGS", "STARLIGHT GLINT", "9.5 AU · ALBEDO",
            "Pearlescent ice world encircled by wide shimmering multi-band rings catching starlight glints.",
            "PLANETARY OBSERVATIONS"
        )
        GenreStellarObject.GLOBULAR_CLUSTER -> SpecimenInfo(
            fig,
            when (spec.variant) {
                SubgenreVariant.VARIANT_A -> "JEWEL-BOX STAR CLUSTER"
                SubgenreVariant.VARIANT_B -> "DOUBLE-CORE GLOBULAR CLUSTER"
                else -> "SPHERICAL GLOBULAR CLUSTER"
            },
            "DENSE NUCLEUS", "HALO STARS", "12 Gyr · M-CLASS",
            "Ancient spherical city of tightly packed stars glowing warmly at the heart of a starlight mist.",
            "CLUSTER CATALOG"
        )
    }
}

/** Editorial serif display style for science book specimen titles. */
internal val ScienceBookSerifTitle = androidx.compose.ui.text.TextStyle(
    fontFamily = FontFamily.Serif,
    fontSize = 31.sp,
    fontWeight = FontWeight.SemiBold,
    color = SpaceTheme.textPrimary
)
