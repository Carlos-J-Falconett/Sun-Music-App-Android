package com.sunmusic.app.core.media

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin real-time Radix-2 FFT audio spectrum analyzer with zero per-frame allocations
 * on the audio thread. Converts raw PCM mono samples into 64 smooth, perceptually weighted,
 * radially seamless frequency levels (`0f..1f`) plus bass/mid/treble/RMS energy metrics.
 *
 * Automatically decimates Hi-Res sample rates (88.2/96 kHz by 2x, 176.4/192 kHz by 4x) so
 * bass bins retain crisp frequency resolution while keeping FFT CPU usage flat, and adapts
 * smoothing constants to the hop duration for consistent visual response at any sample rate.
 */
class AudioSpectrumAnalyzer(
    val fftSize: Int = 1024,
    val radialBandCount: Int = 64
) {
    init {
        require(fftSize > 0 && (fftSize and (fftSize - 1)) == 0) { "fftSize must be a power of 2" }
        require(radialBandCount >= 8 && radialBandCount % 2 == 0) { "radialBandCount must be an even number >= 8" }
    }

    private val halfFft = fftSize / 2
    private val halfBands = radialBandCount / 2

    private val ringBuffer = FloatArray(fftSize)
    private var ringWritePos = 0
    private var samplesSinceLastFft = 0

    // Sample-rate-adaptive decimation and hop size
    private var configuredSampleRate = 44_100
    private var decimationFactor = 1
    private var effectiveSampleRate = 44_100
    private var decimateAccum = 0f
    private var decimateCount = 0
    private var hopSize = 512

    // Hop-duration-normalized smoothing constants so 16 kHz..192 kHz feel identical
    private var bandAttackAlpha = 0.85f
    private var bandReleaseAlpha = 0.40f
    private var scalarAttackAlpha = 0.80f
    private var scalarReleaseAlpha = 0.36f
    private var silenceDecay = 0.54f
    private var peakAttackAlpha = 0.46f
    private var peakDecayDb = 0.24f

    private val hannWindow = FloatArray(fftSize) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))).toFloat()
    }
    private val bitReverse = IntArray(fftSize)
    private val cosTable = FloatArray(halfFft)
    private val sinTable = FloatArray(halfFft)

    private val real = FloatArray(fftSize)
    private val imag = FloatArray(fftSize)
    private val magnitudes = FloatArray(halfFft)
    private val bandDb = FloatArray(halfBands)
    private val smoothedHalfBands = FloatArray(halfBands)
    private val radialOutput = FloatArray(radialBandCount)

    // Precomputed FFT bin ranges for logarithmic frequency bands
    private val bandStartBin = IntArray(halfBands)
    private val bandEndBin = IntArray(halfBands)
    private val bandPerceptualGain = FloatArray(halfBands)

    // Adaptive gain tracking so quiet acoustic tracks and loud masters both look vivid,
    // while true digital silence drops cleanly to 0.
    private var runningPeakDb = -16f
    private var smoothedBass = 0f
    private var smoothedMid = 0f
    private var smoothedTreble = 0f
    private var smoothedRms = 0f

    val bass: Float get() = smoothedBass
    val mid: Float get() = smoothedMid
    val treble: Float get() = smoothedTreble
    val rms: Float get() = smoothedRms

    /** Duration in milliseconds represented by one FFT hop at the active sample rate. */
    val hopDurationMs: Double
        get() = (hopSize.toDouble() * 1_000.0) / effectiveSampleRate.toDouble()

    init {
        val bits = Integer.numberOfTrailingZeros(fftSize)
        for (i in 0 until fftSize) {
            var rev = 0
            var x = i
            for (b in 0 until bits) {
                rev = (rev shl 1) or (x and 1)
                x = x ushr 1
            }
            bitReverse[i] = rev
        }
        for (i in 0 until halfFft) {
            val angle = -2.0 * PI * i / fftSize
            cosTable[i] = cos(angle).toFloat()
            sinTable[i] = sin(angle).toFloat()
        }
        reconfigureParameters(configuredSampleRate)
    }

    fun configure(sampleRateHz: Int) {
        val safeRate = sampleRateHz.coerceIn(8_000, 384_000)
        if (safeRate != configuredSampleRate) {
            configuredSampleRate = safeRate
            reconfigureParameters(safeRate)
        }
        reset()
    }

    fun reset() {
        ringBuffer.fill(0f)
        ringWritePos = 0
        samplesSinceLastFft = 0
        decimateAccum = 0f
        decimateCount = 0
        smoothedHalfBands.fill(0f)
        radialOutput.fill(0f)
        runningPeakDb = -16f
        smoothedBass = 0f
        smoothedMid = 0f
        smoothedTreble = 0f
        smoothedRms = 0f
    }

    /**
     * Pushes mono normalized PCM samples (`-1f..1f`). Returns `true` whenever at least one
     * fresh FFT spectrum frame was computed.
     */
    fun pushMonoSamples(samples: FloatArray, count: Int = samples.size): Boolean =
        pushMonoSamples(samples, count, null)

    /**
     * Pushes mono normalized PCM samples (`-1f..1f`) and invokes [onFrameComputed] with the
     * 0-based hop index within this call for every fresh FFT frame computed.
     */
    fun pushMonoSamples(
        samples: FloatArray,
        count: Int = samples.size,
        onFrameComputed: ((hopIndex: Int) -> Unit)?
    ): Boolean {
        var hopsComputed = 0
        val limit = count.coerceAtMost(samples.size)
        val factor = decimationFactor
        if (factor == 1) {
            for (i in 0 until limit) {
                val raw = samples[i]
                val s = if (raw.isFinite()) raw.coerceIn(-1f, 1f) else 0f
                ringBuffer[ringWritePos] = s
                ringWritePos = (ringWritePos + 1) and (fftSize - 1)
                samplesSinceLastFft++
                if (samplesSinceLastFft >= hopSize) {
                    samplesSinceLastFft = 0
                    computeSpectrumFrame()
                    onFrameComputed?.invoke(hopsComputed)
                    hopsComputed++
                }
            }
        } else {
            val invFactor = 1f / factor.toFloat()
            for (i in 0 until limit) {
                val raw = samples[i]
                val s = if (raw.isFinite()) raw.coerceIn(-1f, 1f) else 0f
                decimateAccum += s
                decimateCount++
                if (decimateCount < factor) continue
                val averaged = decimateAccum * invFactor
                decimateAccum = 0f
                decimateCount = 0
                ringBuffer[ringWritePos] = averaged
                ringWritePos = (ringWritePos + 1) and (fftSize - 1)
                samplesSinceLastFft++
                if (samplesSinceLastFft >= hopSize) {
                    samplesSinceLastFft = 0
                    computeSpectrumFrame()
                    onFrameComputed?.invoke(hopsComputed)
                    hopsComputed++
                }
            }
        }
        return hopsComputed > 0
    }

    /**
     * Copies the current 64 radial levels into [dest] (which must have size >= [radialBandCount]).
     */
    fun copyRadialLevels(dest: FloatArray) {
        radialOutput.copyInto(dest, endIndex = radialBandCount.coerceAtMost(dest.size))
    }

    fun snapshot(): SpectrumSnapshot = SpectrumSnapshot(
        levels = radialOutput.copyOf(),
        bass = smoothedBass,
        mid = smoothedMid,
        treble = smoothedTreble,
        rms = smoothedRms
    )

    private fun reconfigureParameters(inputSampleRate: Int) {
        decimationFactor = when {
            inputSampleRate >= 176_400 -> 4
            inputSampleRate >= 88_200 -> 2
            else -> 1
        }
        effectiveSampleRate = (inputSampleRate / decimationFactor).coerceAtLeast(8_000)

        // ~11-16ms hops (~60-86 Hz), bounded to [256, fftSize/2] for crisp beat response & fast warm-up
        hopSize = (effectiveSampleRate / 60).coerceIn(256, (fftSize / 2).coerceAtLeast(256))

        val hopSec = hopSize.toDouble() / effectiveSampleRate.toDouble()
        bandAttackAlpha = (1.0 - exp(-hopSec / 0.0055)).toFloat().coerceIn(0.25f, 0.92f)
        bandReleaseAlpha = (1.0 - exp(-hopSec / 0.022)).toFloat().coerceIn(0.10f, 0.75f)
        scalarAttackAlpha = (1.0 - exp(-hopSec / 0.0065)).toFloat().coerceIn(0.25f, 0.90f)
        scalarReleaseAlpha = (1.0 - exp(-hopSec / 0.024)).toFloat().coerceIn(0.10f, 0.72f)
        silenceDecay = exp(-hopSec / 0.018).toFloat().coerceIn(0.30f, 0.85f)
        peakAttackAlpha = (1.0 - exp(-hopSec / 0.018)).toFloat().coerceIn(0.15f, 0.75f)
        peakDecayDb = (20.7 * hopSec).toFloat().coerceIn(0.05f, 1.5f)

        recomputeBandMap(effectiveSampleRate)
    }

    private fun recomputeBandMap(sampleRate: Int) {
        val nyquist = sampleRate / 2.0
        val minFreq = 38.0
        val maxFreq = minOf(15_500.0, nyquist * 0.94).coerceAtLeast(minFreq * 4.0)
        val binHz = sampleRate.toDouble() / fftSize.toDouble()
        val logRatio = ln(maxFreq / minFreq)

        for (b in 0 until halfBands) {
            val f0 = minFreq * exp(logRatio * b.toDouble() / halfBands.toDouble())
            val f1 = minFreq * exp(logRatio * (b + 1).toDouble() / halfBands.toDouble())
            val start = (f0 / binHz).toInt().coerceIn(1, halfFft - 1)
            val end = max(start + 1, (f1 / binHz).toInt()).coerceIn(start + 1, halfFft)
            bandStartBin[b] = start
            bandEndBin[b] = end
            // Gentle pink-spectrum perceptual lift toward upper mids/highs so treble & vocals stay vivid
            val t = b.toFloat() / (halfBands - 1).coerceAtLeast(1)
            bandPerceptualGain[b] = 1.0f + (t.pow(0.85f) * 2.2f)
        }
    }

    private fun computeSpectrumFrame() {
        // Unwrap circular buffer into bit-reversed FFT input with Hann window + compute RMS
        var sumSq = 0.0
        for (i in 0 until fftSize) {
            val sample = ringBuffer[(ringWritePos + i) and (fftSize - 1)]
            sumSq += (sample * sample).toDouble()
            val rev = bitReverse[i]
            real[rev] = sample * hannWindow[i]
            imag[rev] = 0f
        }
        val frameRms = sqrt(sumSq / fftSize.toDouble()).toFloat()

        // Fast silence gate so pure digital silence decays cleanly to zero
        if (!frameRms.isFinite() || frameRms < 1e-5f) {
            for (b in 0 until halfBands) {
                smoothedHalfBands[b] *= silenceDecay
                if (smoothedHalfBands[b] < 0.004f) smoothedHalfBands[b] = 0f
            }
            smoothedBass *= silenceDecay
            smoothedMid *= silenceDecay
            smoothedTreble *= silenceDecay
            smoothedRms *= silenceDecay
            writeSeamlessRadialOutput()
            return
        }

        // In-place iterative Cooley-Tukey Radix-2 FFT
        var size = 2
        while (size <= fftSize) {
            val halfSize = size ushr 1
            val tableStep = fftSize / size
            var i = 0
            while (i < fftSize) {
                var k = 0
                for (j in i until i + halfSize) {
                    val wr = cosTable[k]
                    val wi = sinTable[k]
                    val tr = real[j + halfSize] * wr - imag[j + halfSize] * wi
                    val ti = real[j + halfSize] * wi + imag[j + halfSize] * wr
                    real[j + halfSize] = real[j] - tr
                    imag[j + halfSize] = imag[j] - ti
                    real[j] += tr
                    imag[j] += ti
                    k += tableStep
                }
                i += size
            }
            size = size shl 1
        }

        // Compute normalized magnitude spectrum (Hann window coherent gain correction = 2 / N)
        val norm = 2.0f / fftSize.toFloat()
        for (k in 1 until halfFft) {
            val re = real[k]
            val im = imag[k]
            val mag = sqrt(re * re + im * im) * norm
            magnitudes[k] = if (mag.isFinite()) mag else 0f
        }

        // Aggregate bins into 32 logarithmic bands with dB scaling & dynamic peak normalization
        var frameMaxDb = -72f
        for (b in 0 until halfBands) {
            val start = bandStartBin[b]
            val end = bandEndBin[b]
            var peak = 0f
            var avg = 0f
            val count = (end - start).coerceAtLeast(1)
            for (k in start until end) {
                val m = magnitudes[k]
                if (m > peak) peak = m
                avg += m
            }
            avg /= count.toFloat()
            // Blend peak and average so tonal notes and wide percussion both read clearly
            val energy = (peak * 0.65f + avg * 0.35f) * bandPerceptualGain[b]
            val db = (20.0 * log10(energy.toDouble() + 1e-7)).toFloat()
            bandDb[b] = db
            if (db > frameMaxDb) frameMaxDb = db
        }

        // Adaptive ceiling: rises fast on loud hits, relaxes gently on quiet sections (never below -34 dB)
        runningPeakDb = if (frameMaxDb > runningPeakDb) {
            runningPeakDb + (frameMaxDb - runningPeakDb) * peakAttackAlpha
        } else {
            (runningPeakDb - peakDecayDb).coerceAtLeast(-34f)
        }
        val ceilingDb = runningPeakDb.coerceIn(-34f, -2f)
        val floorDb = (ceilingDb - 46f).coerceAtLeast(-78f)
        val spanDb = (ceilingDb - floorDb).coerceAtLeast(18f)

        for (b in 0 until halfBands) {
            val linear = ((bandDb[b] - floorDb) / spanDb).coerceIn(0f, 1f)
            // Mild power curve for punchier dynamic contrast between beats and background
            val shaped = linear.pow(1.22f)
            val prev = smoothedHalfBands[b]
            smoothedHalfBands[b] = if (shaped > prev) {
                prev + (shaped - prev) * bandAttackAlpha
            } else {
                prev + (shaped - prev) * bandReleaseAlpha
            }
        }

        // Compute bass / mid / treble / RMS summary energies (blend peak + average so tonal hits read punchy)
        var bassSum = 0f
        var bassPeak = 0f
        var midSum = 0f
        var midPeak = 0f
        var trebleSum = 0f
        var treblePeak = 0f
        val bassEnd = (halfBands * 0.25f).toInt().coerceAtLeast(1)
        val midEnd = (halfBands * 0.68f).toInt().coerceAtLeast(bassEnd + 1)
        for (b in 0 until halfBands) {
            val v = smoothedHalfBands[b]
            when {
                b < bassEnd -> {
                    bassSum += v
                    if (v > bassPeak) bassPeak = v
                }
                b < midEnd -> {
                    midSum += v
                    if (v > midPeak) midPeak = v
                }
                else -> {
                    trebleSum += v
                    if (v > treblePeak) treblePeak = v
                }
            }
        }
        val bassAvg = bassSum / bassEnd
        val midAvg = midSum / (midEnd - bassEnd).coerceAtLeast(1)
        val trebleAvg = trebleSum / (halfBands - midEnd).coerceAtLeast(1)
        val bassTarget = (bassPeak * 0.50f + bassAvg * 0.50f).coerceIn(0f, 1f)
        val midTarget = (midPeak * 0.50f + midAvg * 0.50f).coerceIn(0f, 1f)
        val trebleTarget = (treblePeak * 0.50f + trebleAvg * 0.50f).coerceIn(0f, 1f)
        val rmsTarget = (frameRms * 2.8f).coerceIn(0f, 1f)

        smoothedBass = smoothScalar(smoothedBass, bassTarget)
        smoothedMid = smoothScalar(smoothedMid, midTarget)
        smoothedTreble = smoothScalar(smoothedTreble, trebleTarget)
        smoothedRms = smoothScalar(smoothedRms, rmsTarget)

        writeSeamlessRadialOutput()
    }

    private fun smoothScalar(prev: Float, target: Float): Float {
        val alpha = if (target > prev) scalarAttackAlpha else scalarReleaseAlpha
        return (prev + (target - prev) * alpha).coerceIn(0f, 1f)
    }

    /**
     * Maps 32 logarithmic bands seamlessly around the 64-slot 360-degree sun ring by mirroring
     * (`0..31` on the right semicircle, `31..0` on the left semicircle) with gentle 3-tap spatial
     * smoothing so there is no visual discontinuity at 12 o'clock or 6 o'clock.
     */
    private fun writeSeamlessRadialOutput() {
        for (i in 0 until halfBands) {
            val v = smoothedHalfBands[i]
            radialOutput[i] = v
            radialOutput[radialBandCount - 1 - i] = v
        }
        // Subtle 3-tap wrap-around spatial blend so adjacent flames feel fluid yet preserve punch
        val first = radialOutput[0]
        val last = radialOutput[radialBandCount - 1]
        var prev = last
        for (i in 0 until radialBandCount) {
            val curr = radialOutput[i]
            val next = if (i + 1 < radialBandCount) radialOutput[i + 1] else first
            radialOutput[i] = (prev * 0.18f + curr * 0.64f + next * 0.18f).coerceIn(0f, 1f)
            prev = curr
        }
    }
}

data class SpectrumSnapshot(
    val levels: FloatArray,
    val bass: Float = 0f,
    val mid: Float = 0f,
    val treble: Float = 0f,
    val rms: Float = 0f,
    val timestampMs: Long = 0L
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpectrumSnapshot) return false
        return levels.contentEquals(other.levels) &&
            bass == other.bass &&
            mid == other.mid &&
            treble == other.treble &&
            rms == other.rms &&
            timestampMs == other.timestampMs
    }

    override fun hashCode(): Int {
        var result = levels.contentHashCode()
        result = 31 * result + bass.hashCode()
        result = 31 * result + mid.hashCode()
        result = 31 * result + treble.hashCode()
        result = 31 * result + rms.hashCode()
        result = 31 * result + timestampMs.hashCode()
        return result
    }
}
