package com.sunmusic.app.core.media

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.sunmusic.app.core.model.EqPreset
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * In-process lock-free parameter bus bridging [PlaybackController] / Equalizer UI
 * to [SunEqualizerAudioProcessor] inside [SunPlaybackService].
 */
object SunEqualizerBus {
    data class EqParams(
        val enabled: Boolean,
        val gainsDb: FloatArray,
        val revision: Long
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is EqParams) return false
            return enabled == other.enabled &&
                revision == other.revision &&
                gainsDb.contentEquals(other.gainsDb)
        }

        override fun hashCode(): Int {
            var result = enabled.hashCode()
            result = 31 * result + gainsDb.contentHashCode()
            result = 31 * result + revision.hashCode()
            return result
        }
    }

    private val paramsRef = AtomicReference(
        EqParams(
            enabled = false,
            gainsDb = EqPreset.FLAT.gainsDb.toFloatArray(),
            revision = 0L
        )
    )

    val current: EqParams
        get() = paramsRef.get()

    fun update(isEnabled: Boolean, newGainsDb: List<Float>) {
        val arr = FloatArray(10) { idx ->
            val raw = newGainsDb.getOrElse(idx) { 0f }
            if (raw.isFinite()) raw.coerceIn(-12f, 12f) else 0f
        }
        while (true) {
            val prev = paramsRef.get()
            val next = EqParams(
                enabled = isEnabled,
                gainsDb = arr,
                revision = prev.revision + 1L
            )
            if (paramsRef.compareAndSet(prev, next)) break
        }
    }
}

/**
 * Pure-Kotlin 10-band Audio EQ Cookbook peaking biquad filter bank.
 * Runs in real-time with zero per-buffer allocations, C1-continuous soft limiting,
 * cascade-accurate headroom attenuation, zipper-free gain/wet smoothing, and NaN protection.
 */
class TenBandBiquadEq {
    companion object {
        val CENTER_FREQUENCIES_HZ = doubleArrayOf(
            31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0
        )
        private const val Q = 1.41421356237
        private const val SOFT_KNEE = 0.96
        private const val SOFT_KNEE_HEADROOM = 1.0 - SOFT_KNEE // 0.04
        private const val RAMP_SAMPLES = 64
        private const val CASCADE_PROBE_COUNT = 64
    }

    private var sampleRate = 44_100
    private var channels = 2
    private val currentGains = FloatArray(10)
    private var targetPreGain = 1.0
    private var targetWetMix = 1.0

    // Normalized Direct Form II Transposed biquad coefficients per band (10 bands)
    private val b0 = DoubleArray(10) { 1.0 }
    private val b1 = DoubleArray(10)
    private val b2 = DoubleArray(10)
    private val a1 = DoubleArray(10)
    private val a2 = DoubleArray(10)
    private val activeBand = BooleanArray(10)

    // Filter state per [band * channels + channel]
    private var z1 = DoubleArray(10 * 2)
    private var z2 = DoubleArray(10 * 2)

    // Per-channel smoothing ramps for preGain and wet/dry crossfade (~64 samples)
    private var chPreGain = DoubleArray(2) { 1.0 }
    private var chPreGainStep = DoubleArray(2)
    private var chPreGainStepsLeft = IntArray(2)

    private var chWetMix = DoubleArray(2) { 1.0 }
    private var chWetMixStep = DoubleArray(2)
    private var chWetMixStepsLeft = IntArray(2)

    fun configure(sampleRateHz: Int, channelCount: Int) {
        sampleRate = sampleRateHz.coerceIn(8_000, 384_000)
        channels = channelCount.coerceIn(1, 8)
        z1 = DoubleArray(10 * channels)
        z2 = DoubleArray(10 * channels)
        chPreGain = DoubleArray(channels) { targetPreGain }
        chPreGainStep = DoubleArray(channels)
        chPreGainStepsLeft = IntArray(channels)
        chWetMix = DoubleArray(channels) { targetWetMix }
        chWetMixStep = DoubleArray(channels)
        chWetMixStepsLeft = IntArray(channels)
        recomputeCoefficients(currentGains, snapPreGain = true)
    }

    fun resetState() {
        z1.fill(0.0)
        z2.fill(0.0)
        chPreGain.fill(targetPreGain)
        chPreGainStep.fill(0.0)
        chPreGainStepsLeft.fill(0)
        chWetMix.fill(targetWetMix)
        chWetMixStep.fill(0.0)
        chWetMixStepsLeft.fill(0)
    }

    fun setGainsDb(gainsDb: FloatArray) {
        for (i in 0 until 10) {
            val raw = gainsDb.getOrElse(i) { 0f }
            currentGains[i] = if (raw.isFinite()) raw.coerceIn(-12f, 12f) else 0f
        }
        recomputeCoefficients(currentGains, snapPreGain = false)
    }

    /**
     * Initiates a ~64-sample linear wet/dry crossfade so enabling or disabling the EQ
     * never creates an audible pop or step click.
     */
    fun rampWetMixTo(target: Double, resetCurrentTo: Double? = null) {
        val clampedTarget = target.coerceIn(0.0, 1.0)
        targetWetMix = clampedTarget
        for (c in 0 until channels) {
            val start = resetCurrentTo?.coerceIn(0.0, 1.0) ?: chWetMix[c]
            chWetMix[c] = start
            val delta = clampedTarget - start
            if (abs(delta) < 1e-6) {
                chWetMix[c] = clampedTarget
                chWetMixStep[c] = 0.0
                chWetMixStepsLeft[c] = 0
            } else {
                chWetMixStep[c] = delta / RAMP_SAMPLES.toDouble()
                chWetMixStepsLeft[c] = RAMP_SAMPLES
            }
        }
    }

    /**
     * True once every channel has completed ramping to 0% wet (pure dry passthrough).
     */
    fun isFullyDry(): Boolean {
        if (targetWetMix > 1e-6) return false
        for (c in 0 until channels) {
            if (chWetMixStepsLeft[c] > 0 || chWetMix[c] > 1e-6) return false
        }
        return true
    }

    private fun clearBandState(band: Int) {
        val offset = band * channels
        for (c in 0 until channels) {
            z1[offset + c] = 0.0
            z2[offset + c] = 0.0
        }
    }

    private fun recomputeCoefficients(gains: FloatArray, snapPreGain: Boolean) {
        val fs = sampleRate.toDouble()
        var anyActive = false
        for (i in 0 until 10) {
            val db = gains[i].toDouble()
            val freq = CENTER_FREQUENCIES_HZ[i]
            val wasActive = activeBand[i]
            // Skip bands near/above Nyquist or effectively flat (0 dB)
            val nowActive = abs(db) >= 0.05 && freq < fs * 0.46
            if (wasActive != nowActive) {
                clearBandState(i)
            }
            activeBand[i] = nowActive
            if (!nowActive) {
                b0[i] = 1.0
                b1[i] = 0.0
                b2[i] = 0.0
                a1[i] = 0.0
                a2[i] = 0.0
                continue
            }
            anyActive = true
            val aAmp = 10.0.pow(db / 40.0)
            val omega = 2.0 * PI * freq / fs
            val sinW = sin(omega)
            val cosW = cos(omega)
            val alpha = sinW / (2.0 * Q)

            val rawB0 = 1.0 + alpha * aAmp
            val rawB1 = -2.0 * cosW
            val rawB2 = 1.0 - alpha * aAmp
            val rawA0 = 1.0 + alpha / aAmp
            val rawA1 = -2.0 * cosW
            val rawA2 = 1.0 - alpha / aAmp

            b0[i] = rawB0 / rawA0
            b1[i] = rawB1 / rawA0
            b2[i] = rawB2 / rawA0
            a1[i] = rawA1 / rawA0
            a2[i] = rawA2 / rawA0
        }

        val newPreGain = if (!anyActive) {
            1.0
        } else {
            val peakCascadeDb = estimatePeakCascadeBoostDb(fs)
            if (peakCascadeDb > 0.0) {
                val headroomDb = -(peakCascadeDb * 0.75).coerceAtMost(16.0)
                10.0.pow(headroomDb / 20.0)
            } else {
                1.0
            }
        }
        targetPreGain = newPreGain

        for (c in 0 until channels) {
            if (snapPreGain) {
                chPreGain[c] = newPreGain
                chPreGainStep[c] = 0.0
                chPreGainStepsLeft[c] = 0
            } else {
                val delta = newPreGain - chPreGain[c]
                if (abs(delta) < 1e-6) {
                    chPreGain[c] = newPreGain
                    chPreGainStep[c] = 0.0
                    chPreGainStepsLeft[c] = 0
                } else {
                    chPreGainStep[c] = delta / RAMP_SAMPLES.toDouble()
                    chPreGainStepsLeft[c] = RAMP_SAMPLES
                }
            }
        }
    }

    /**
     * Evaluates the true cascaded magnitude response across log-spaced frequencies and all
     * band center frequencies so overlapping adjacent positive boosts receive accurate headroom.
     */
    private fun estimatePeakCascadeBoostDb(fs: Double): Double {
        val minFreq = 20.0
        val maxFreq = minOf(20_000.0, fs * 0.48).coerceAtLeast(minFreq * 2.0)
        val logRatio = ln(maxFreq / minFreq)
        var maxMagSq = 1.0

        for (p in 0 until CASCADE_PROBE_COUNT) {
            val freq = minFreq * exp(logRatio * p.toDouble() / (CASCADE_PROBE_COUNT - 1).toDouble())
            val magSq = cascadeMagnitudeSquaredAt(freq, fs)
            if (magSq > maxMagSq) maxMagSq = magSq
        }
        for (i in 0 until 10) {
            if (!activeBand[i]) continue
            val magSq = cascadeMagnitudeSquaredAt(CENTER_FREQUENCIES_HZ[i], fs)
            if (magSq > maxMagSq) maxMagSq = magSq
        }
        if (maxMagSq <= 1.0 || !maxMagSq.isFinite()) return 0.0
        return 20.0 * log10(sqrt(maxMagSq))
    }

    private fun cascadeMagnitudeSquaredAt(freqHz: Double, fs: Double): Double {
        val omega = 2.0 * PI * freqHz / fs
        val cos1 = cos(omega)
        val sin1 = sin(omega)
        val cos2 = 2.0 * cos1 * cos1 - 1.0
        val sin2 = 2.0 * sin1 * cos1

        var totalMagSq = 1.0
        for (i in 0 until 10) {
            if (!activeBand[i]) continue
            val numRe = b0[i] + b1[i] * cos1 + b2[i] * cos2
            val numIm = -(b1[i] * sin1 + b2[i] * sin2)
            val denRe = 1.0 + a1[i] * cos1 + a2[i] * cos2
            val denIm = -(a1[i] * sin1 + a2[i] * sin2)
            val denSq = denRe * denRe + denIm * denIm
            if (denSq > 1e-18) {
                totalMagSq *= (numRe * numRe + numIm * numIm) / denSq
            }
        }
        return totalMagSq
    }

    fun hasActiveBands(): Boolean = activeBand.any { it }

    fun processSample(sample: Float, channel: Int): Float =
        processSampleDouble(sample.toDouble(), channel).toFloat()

    fun processSampleDouble(sample: Double, channel: Int): Double {
        val dry = if (sample.isFinite()) sample else 0.0
        val ch = channel.coerceIn(0, channels - 1)

        val gain = if (chPreGainStepsLeft[ch] > 0) {
            chPreGainStepsLeft[ch]--
            val next = if (chPreGainStepsLeft[ch] == 0) targetPreGain else chPreGain[ch] + chPreGainStep[ch]
            chPreGain[ch] = next
            next
        } else {
            chPreGain[ch]
        }

        val wet = if (chWetMixStepsLeft[ch] > 0) {
            chWetMixStepsLeft[ch]--
            val next = if (chWetMixStepsLeft[ch] == 0) targetWetMix else chWetMix[ch] + chWetMixStep[ch]
            chWetMix[ch] = next
            next
        } else {
            chWetMix[ch]
        }

        var x = dry * gain
        for (band in 0 until 10) {
            if (!activeBand[band]) continue
            val stateIdx = band * channels + ch
            val y = b0[band] * x + z1[stateIdx]
            val nextZ1 = b1[band] * x - a1[band] * y + z2[stateIdx]
            val nextZ2 = b2[band] * x - a2[band] * y
            if (!y.isFinite() || !nextZ1.isFinite() || !nextZ2.isFinite()) {
                z1[stateIdx] = 0.0
                z2[stateIdx] = 0.0
                x = 0.0
            } else {
                z1[stateIdx] = nextZ1
                z2[stateIdx] = nextZ2
                x = y
            }
        }

        val mixed = if (wet >= 1.0 - 1e-6) {
            x
        } else if (wet <= 1e-6) {
            dry
        } else {
            dry + (x - dry) * wet
        }

        // C1-continuous soft limiter beyond +/-0.96 so boosted bass never clips or steps discontinuously
        val absX = abs(mixed)
        val out = if (absX > SOFT_KNEE) {
            val sign = if (mixed >= 0.0) 1.0 else -1.0
            sign * (SOFT_KNEE + SOFT_KNEE_HEADROOM * tanh((absX - SOFT_KNEE) / SOFT_KNEE_HEADROOM))
        } else {
            mixed
        }
        return if (out.isFinite()) out.coerceIn(-1.0, 1.0) else 0.0
    }
}

/**
 * True per-app 10-band biquad EQ [BaseAudioProcessor] installed in ExoPlayer's `DefaultAudioSink`
 * inside [SunPlaybackService]. Supports 16/24/32-bit integer (little & big endian) and 32-bit float
 * Hi-Res PCM across all Android OEMs without relying on deprecated global audio session `0`.
 */
@OptIn(UnstableApi::class)
class SunEqualizerAudioProcessor : BaseAudioProcessor() {

    private val dsp = TenBandBiquadEq()
    private var appliedRevision: Long = -1L
    private var wasEffectivelyActive = false

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val supported = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_16BIT_BIG_ENDIAN,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN,
            C.ENCODING_PCM_FLOAT -> inputAudioFormat.channelCount in 1..8 && inputAudioFormat.sampleRate > 0
            else -> false
        }
        if (!supported) return AudioFormat.NOT_SET
        dsp.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        wasEffectivelyActive = false
        appliedRevision = -1L
        syncParametersIfNeeded(isConfigure = true)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val shouldProcess = syncParametersIfNeeded(isConfigure = false)
        if (!shouldProcess) {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        val channels = inputAudioFormat.channelCount
        val bytesPerSample = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 2
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 4
            else -> {
                val out = replaceOutputBuffer(remaining)
                out.put(inputBuffer)
                out.flip()
                return
            }
        }
        val frameBytes = bytesPerSample * channels
        val frames = remaining / frameBytes
        if (frames <= 0) return

        val out = replaceOutputBuffer(frames * frameBytes)
        val origOrder = inputBuffer.order()
        try {
            when (inputAudioFormat.encoding) {
                C.ENCODING_PCM_16BIT -> {
                    inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
                    out.order(ByteOrder.LITTLE_ENDIAN)
                    for (f in 0 until frames) {
                        for (c in 0 until channels) {
                            val s = inputBuffer.short.toDouble() / 32_768.0
                            val processed = dsp.processSampleDouble(s, c)
                            val pcm16 = (processed * 32_768.0).roundToInt()
                                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            out.putShort(pcm16.toShort())
                        }
                    }
                }
                C.ENCODING_PCM_16BIT_BIG_ENDIAN -> {
                    for (f in 0 until frames) {
                        for (c in 0 until channels) {
                            val hi = inputBuffer.get().toInt()
                            val lo = inputBuffer.get().toInt() and 0xFF
                            val s = ((hi shl 8) or lo).toDouble() / 32_768.0
                            val processed = dsp.processSampleDouble(s, c)
                            val pcm16 = (processed * 32_768.0).roundToInt()
                                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            out.put(((pcm16 ushr 8) and 0xFF).toByte())
                            out.put((pcm16 and 0xFF).toByte())
                        }
                    }
                }
                C.ENCODING_PCM_24BIT -> {
                    for (f in 0 until frames) {
                        for (c in 0 until channels) {
                            val b0 = inputBuffer.get().toInt() and 0xFF
                            val b1 = inputBuffer.get().toInt() and 0xFF
                            val b2 = inputBuffer.get().toInt() // signed MSB sign-extends bit 23
                            val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                            val processed = dsp.processSampleDouble(sample24.toDouble() / 8_388_608.0, c)
                            val pcm24 = (processed * 8_388_608.0).roundToInt()
                                .coerceIn(-8_388_608, 8_388_607)
                            out.put((pcm24 and 0xFF).toByte())
                            out.put(((pcm24 ushr 8) and 0xFF).toByte())
                            out.put(((pcm24 ushr 16) and 0xFF).toByte())
                        }
                    }
                }
                C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                    for (f in 0 until frames) {
                        for (c in 0 until channels) {
                            val b2 = inputBuffer.get().toInt() // signed MSB sign-extends bit 23
                            val b1 = inputBuffer.get().toInt() and 0xFF
                            val b0 = inputBuffer.get().toInt() and 0xFF
                            val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                            val processed = dsp.processSampleDouble(sample24.toDouble() / 8_388_608.0, c)
                            val pcm24 = (processed * 8_388_608.0).roundToInt()
                                .coerceIn(-8_388_608, 8_388_607)
                            out.put(((pcm24 ushr 16) and 0xFF).toByte())
                            out.put(((pcm24 ushr 8) and 0xFF).toByte())
                            out.put((pcm24 and 0xFF).toByte())
                        }
                    }
                }
                C.ENCODING_PCM_32BIT -> {
                    inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
                    out.order(ByteOrder.LITTLE_ENDIAN)
                    for (f in 0 until frames) {
                        for (c in 0 until channels) {
                            val s = inputBuffer.int.toDouble() / 2_147_483_648.0
                            val processed = dsp.processSampleDouble(s, c)
                            val pcm32 = (processed * 2_147_483_648.0).roundToLong()
                                .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                                .toInt()
                            out.putInt(pcm32)
                        }
                    }
                }
                C.ENCODING_PCM_32BIT_BIG_ENDIAN -> {
                    for (f in 0 until frames) {
                        for (c in 0 until channels) {
                            val b3 = inputBuffer.get().toInt()
                            val b2 = inputBuffer.get().toInt() and 0xFF
                            val b1 = inputBuffer.get().toInt() and 0xFF
                            val b0 = inputBuffer.get().toInt() and 0xFF
                            val sample32 = (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
                            val processed = dsp.processSampleDouble(sample32.toDouble() / 2_147_483_648.0, c)
                            val pcm32 = (processed * 2_147_483_648.0).roundToLong()
                                .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                                .toInt()
                            out.put(((pcm32 ushr 24) and 0xFF).toByte())
                            out.put(((pcm32 ushr 16) and 0xFF).toByte())
                            out.put(((pcm32 ushr 8) and 0xFF).toByte())
                            out.put((pcm32 and 0xFF).toByte())
                        }
                    }
                }
                C.ENCODING_PCM_FLOAT -> {
                    inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
                    out.order(ByteOrder.LITTLE_ENDIAN)
                    for (f in 0 until frames) {
                        for (c in 0 until channels) {
                            val s = inputBuffer.float.toDouble()
                            out.putFloat(dsp.processSampleDouble(s, c).toFloat())
                        }
                    }
                }
                else -> out.put(inputBuffer)
            }
        } finally {
            inputBuffer.order(origOrder)
        }
        out.flip()
    }

    override fun onFlush() {
        dsp.resetState()
        if (!wasEffectivelyActive) {
            dsp.rampWetMixTo(0.0, resetCurrentTo = 0.0)
        }
    }

    override fun onReset() {
        dsp.resetState()
        wasEffectivelyActive = false
        appliedRevision = -1L
    }

    /**
     * Atomically pulls the latest EQ parameters from [SunEqualizerBus] and manages click-free
     * wet/dry transitions. Returns `true` while DSP samples need to be processed (including the
     * 64-sample fade-out tail when disabling EQ).
     */
    private fun syncParametersIfNeeded(isConfigure: Boolean): Boolean {
        val params = SunEqualizerBus.current
        if (params.revision != appliedRevision) {
            appliedRevision = params.revision
            dsp.setGainsDb(params.gainsDb)
        }

        val nowActive = params.enabled && dsp.hasActiveBands()
        if (isConfigure) {
            wasEffectivelyActive = nowActive
            val initialWet = if (nowActive) 1.0 else 0.0
            dsp.rampWetMixTo(initialWet, resetCurrentTo = initialWet)
            return nowActive
        }

        if (nowActive && !wasEffectivelyActive) {
            // Fresh enable: clear any stale biquad delay lines before ramping wet mix 0 -> 1
            if (dsp.isFullyDry()) {
                dsp.resetState()
                dsp.rampWetMixTo(1.0, resetCurrentTo = 0.0)
            } else {
                dsp.rampWetMixTo(1.0)
            }
            wasEffectivelyActive = true
        } else if (!nowActive && wasEffectivelyActive) {
            // Smoothly ramp wet mix 1 -> 0 over 64 samples before dropping to bit-perfect passthrough
            dsp.rampWetMixTo(0.0)
            wasEffectivelyActive = false
        }

        return wasEffectivelyActive || !dsp.isFullyDry()
    }
}
