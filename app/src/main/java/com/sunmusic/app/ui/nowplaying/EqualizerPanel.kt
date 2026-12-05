package com.sunmusic.app.ui.nowplaying

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.model.EqPreset
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MinEqDb = -12f
private const val MaxEqDb = 12f

@Composable
fun EqualizerPanel(
    enabled: Boolean,
    gainsDb: List<Float>,
    isPerTrackEq: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onChangeBand: (Int, Float) -> Unit,
    onSelectPreset: (EqPreset) -> Unit,
    onToggleSavePerSong: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onPreviewBand: ((Int, Float) -> Unit)? = null,
    onCommitBands: (() -> Unit)? = null
) {
    val colors = LocalSunColors.current
    val bandCount = EqPreset.BAND_LABELS.size

    // Local draft curve while dragging: updates DSP immediately without triggering full-app
    // DataStore/Room writes on every frame or snapping thumbs backward while async saves settle.
    val draftGains = remember {
        mutableStateListOf<Float>().apply {
            for (i in 0 until bandCount) {
                add(gainsDb.getOrElse(i) { 0f })
            }
        }
    }
    val draggingBands = remember { mutableSetOf<Int>() }

    LaunchedEffect(gainsDb) {
        for (i in 0 until bandCount) {
            if (i !in draggingBands) {
                val incoming = gainsDb.getOrElse(i) { 0f }
                if (draftGains[i] != incoming) {
                    draftGains[i] = incoming
                }
            }
        }
    }

    val previewBandNow by rememberUpdatedState(onPreviewBand)
    val changeBandNow by rememberUpdatedState(onChangeBand)
    val commitBandsNow by rememberUpdatedState(onCommitBands)

    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
            .background(colors.card.copy(alpha = 0.88f))
            .border(1.dp, colors.cardBorder, RoundedCornerShape(24.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        // Header row: Equalizer + On/Off switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "EQUALIZER",
                    style = SunMonoMicroStyle,
                    color = colors.secondaryInk
                )
                Text(
                    text = if (isPerTrackEq) "Custom for this song" else "Global 10-band EQ",
                    fontSize = 12.sp,
                    color = colors.mutedInk
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggleEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.card,
                    checkedTrackColor = colors.accent
                )
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Preset chips row (highlights whichever preset matches the active 10-band curve)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            EqPreset.entries.forEach { preset ->
                val isSelected = draftGains.size == preset.gainsDb.size &&
                    draftGains.indices.all { i -> abs(draftGains[i] - preset.gainsDb[i]) < 0.15f }
                val chipBg = when {
                    !enabled -> colors.segmentTrack.copy(alpha = if (isSelected) 0.65f else 0.45f)
                    isSelected -> colors.accent
                    else -> colors.segmentTrack
                }
                val chipFg = when {
                    !enabled -> colors.mutedInk.copy(alpha = 0.65f)
                    isSelected -> colors.accentTextDark
                    else -> colors.ink
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(chipBg)
                        .clickable(enabled = enabled) {
                            preset.gainsDb.forEachIndexed { idx, db ->
                                if (idx < draftGains.size) draftGains[idx] = db
                            }
                            onSelectPreset(preset)
                        }
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = preset.label,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = chipFg,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 10 native vertical band faders (31Hz .. 16kHz)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EqPreset.BAND_LABELS.forEachIndexed { idx, label ->
                val value = draftGains[idx]
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = value.roundToInt().let { if (it > 0) "+$it" else "$it" },
                        style = SunMonoTinyStyle.copy(fontSize = 9.sp, letterSpacing = 0.sp),
                        color = if (enabled) colors.ink else colors.mutedInk,
                        maxLines = 1,
                        softWrap = false
                    )

                    EqBandFader(
                        label = label,
                        value = value,
                        enabled = enabled,
                        accentColor = colors.accent,
                        trackColor = colors.segmentTrack,
                        zeroTickColor = colors.mutedInk.copy(alpha = 0.35f),
                        thumbCoreColor = colors.card,
                        disabledColor = colors.mutedInk.copy(alpha = 0.45f),
                        onValuePreview = { nextDb ->
                            draftGains[idx] = nextDb
                            val preview = previewBandNow
                            if (preview != null) {
                                preview(idx, nextDb)
                            } else {
                                changeBandNow(idx, nextDb)
                            }
                        },
                        onDragStateChanged = { dragging ->
                            if (dragging) {
                                draggingBands.add(idx)
                            } else {
                                draggingBands.remove(idx)
                            }
                        },
                        onCommit = { finalDb ->
                            draftGains[idx] = finalDb
                            val commit = commitBandsNow
                            if (commit != null) {
                                previewBandNow?.invoke(idx, finalDb)
                                commit()
                            } else {
                                changeBandNow(idx, finalDb)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    )

                    Text(
                        text = label,
                        style = SunMonoTinyStyle.copy(fontSize = 8.5.sp, letterSpacing = 0.sp),
                        color = if (enabled) colors.secondaryInk else colors.mutedInk,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Per-song EQ toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(colors.segmentTrack.copy(alpha = 0.6f))
                .toggleable(
                    value = isPerTrackEq,
                    role = Role.Switch,
                    onValueChange = onToggleSavePerSong
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Save for this song",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.ink
            )
            Text(
                text = if (isPerTrackEq) "ON" else "GLOBAL",
                style = SunMonoTinyStyle,
                color = if (isPerTrackEq) colors.accentInk else colors.secondaryInk
            )
        }
    }
}

@Composable
private fun EqBandFader(
    label: String,
    value: Float,
    enabled: Boolean,
    accentColor: Color,
    trackColor: Color,
    zeroTickColor: Color,
    thumbCoreColor: Color,
    disabledColor: Color,
    onValuePreview: (Float) -> Unit,
    onDragStateChanged: (Boolean) -> Unit,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var isDragging by remember { mutableStateOf(false) }
    val previewNow by rememberUpdatedState(onValuePreview)
    val dragStateNow by rememberUpdatedState(onDragStateChanged)
    val commitNow by rememberUpdatedState(onCommit)
    val valueNow by rememberUpdatedState(value)

    Canvas(
        modifier = modifier
            .semantics {
                contentDescription = "$label Hz band, ${value.roundToInt()} decibels"
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = value.coerceIn(MinEqDb, MaxEqDb),
                    range = MinEqDb..MaxEqDb
                )
                if (enabled) {
                    setProgress { targetValue ->
                        val clamped = targetValue.coerceIn(MinEqDb, MaxEqDb)
                        commitNow(clamped)
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val thumbRadiusPx = 7.dp.toPx()
                val verticalMarginPx = thumbRadiusPx + 2.dp.toPx()

                fun yToDb(y: Float): Float {
                    val topY = verticalMarginPx
                    val bottomY = (size.height - verticalMarginPx).coerceAtLeast(topY + 1f)
                    val fraction = ((bottomY - y) / (bottomY - topY)).coerceIn(0f, 1f)
                    val rawDb = MinEqDb + fraction * (MaxEqDb - MinEqDb)
                    return if (abs(rawDb) < 0.25f) 0f else rawDb
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    var latestDb = yToDb(down.position.y)
                    isDragging = true
                    dragStateNow(true)
                    previewNow(latestDb)

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            val nextDb = yToDb(change.position.y)
                            if (nextDb != latestDb) {
                                latestDb = nextDb
                                previewNow(latestDb)
                            }
                        }
                    } finally {
                        isDragging = false
                        dragStateNow(false)
                        commitNow(latestDb)
                    }
                }
            }
    ) {
        val cx = size.width / 2f
        val thumbRadius = 7.dp.toPx()
        val margin = (thumbRadius + 2.dp.toPx()).coerceAtMost(size.height / 2f)
        val topY = margin
        val bottomY = (size.height - margin).coerceAtLeast(topY)
        val span = bottomY - topY

        val clampedDb = valueNow.coerceIn(MinEqDb, MaxEqDb)
        val fraction = (clampedDb - MinEqDb) / (MaxEqDb - MinEqDb)
        val thumbY = bottomY - fraction * span
        val zeroY = bottomY - 0.5f * span

        val trackWidth = 4.dp.toPx()
        val activeColor = if (enabled) accentColor else disabledColor

        // Subtle 0 dB center reference tick
        val tickHalfWidth = 5.dp.toPx()
        drawLine(
            color = zeroTickColor,
            start = Offset(cx - tickHalfWidth, zeroY),
            end = Offset(cx + tickHalfWidth, zeroY),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round
        )

        // Full inactive vertical track
        drawLine(
            color = if (enabled) trackColor else trackColor.copy(alpha = 0.5f),
            start = Offset(cx, topY),
            end = Offset(cx, bottomY),
            strokeWidth = trackWidth,
            cap = StrokeCap.Round
        )

        // Active bipolar fill from 0 dB center to thumb
        drawLine(
            color = activeColor,
            start = Offset(cx, zeroY),
            end = Offset(cx, thumbY),
            strokeWidth = trackWidth,
            cap = StrokeCap.Round
        )

        // Tactile thumb (14dp diameter visual, zero cross-band overlap)
        if (isDragging && enabled) {
            drawCircle(
                color = activeColor.copy(alpha = 0.22f),
                radius = thumbRadius + 3.5.dp.toPx(),
                center = Offset(cx, thumbY)
            )
        }
        drawCircle(
            color = activeColor,
            radius = thumbRadius,
            center = Offset(cx, thumbY)
        )
        drawCircle(
            color = thumbCoreColor,
            radius = 3.2.dp.toPx(),
            center = Offset(cx, thumbY)
        )
    }
}
