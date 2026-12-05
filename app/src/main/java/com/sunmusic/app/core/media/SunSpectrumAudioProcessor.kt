package com.sunmusic.app.core.media

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Lock-free in-process bus bridging ExoPlayer's real-time PCM [SunSpectrumAudioProcessor]
 * in [SunPlaybackService] to Compose UI (`DiscStageView`) and [PlaybackController] with
 * zero IPC overhead, zero `RECORD_AUDIO` permission requirement, and zero audio-thread heap
 * allocations or lock contention.
 *
 * Uses pre-allocated ring buffer slots protected by a per-slot seqlock + single-producer
 * sequence counter so latency-aligned frames (~95ms AudioTrack output compensation) can be
 * read concurrently without blocking the real-time audio thread.
 */
object SunAudioSpectrumBus {
    private const val BAND_COUNT = 64
    private const val RING_SIZE = 32 // power of 2
    private const val RING_MASK = RING_SIZE - 1
    private const val AUDIO_OUTPUT_COMPENSATION_MS = 95L
    private const val STALE_AUDIO_MS = 450L
    private const val CONSUMER_IDLE_MS = 1_000L

    private class RingSlot {
        @Volatile
        var seq: Long = 0L // odd = write in progress, even = stable
        val levels: FloatArray = FloatArray(BAND_COUNT)
        var bass: Float = 0f
        var mid: Float = 0f
        var treble: Float = 0f
        var rms: Float = 0f
        var timestampMs: Long = 0L
    }

    private val slots = Array(RING_SIZE) { RingSlot() }

    @Volatile
    private var writeSeq: Long = 0L

    @Volatile
    private var validFromSeq: Long = 0L

    @Volatile
    private var lastPublishMs: Long = 0L

    @Volatile
    private var lastConsumerReadMs: Long = 0L

    /**
     * True while some UI has read the bus recently. The audio thread skips FFT analysis otherwise
     * (screen off, app in background, visualizer disabled or covered), saving CPU and battery.
     */
    fun hasActiveConsumer(nowMs: Long = SystemClock.elapsedRealtime()): Boolean =
        nowMs - lastConsumerReadMs <= CONSUMER_IDLE_MS

    /**
     * Zero-allocation single-producer publish directly from [AudioSpectrumAnalyzer] into the next
     * pre-allocated ring buffer slot.
     */
    fun publishFrom(analyzer: AudioSpectrumAnalyzer, nowMs: Long = SystemClock.elapsedRealtime()) {
        val nextSeq = writeSeq + 1L
        val slot = slots[(nextSeq and RING_MASK.toLong()).toInt()]
        slot.seq = nextSeq * 2L - 1L
        analyzer.copyRadialLevels(slot.levels)
        slot.bass = analyzer.bass
        slot.mid = analyzer.mid
        slot.treble = analyzer.treble
        slot.rms = analyzer.rms
        slot.timestampMs = nowMs
        slot.seq = nextSeq * 2L
        lastPublishMs = nowMs
        writeSeq = nextSeq
    }

    fun clear() {
        validFromSeq = writeSeq
        lastPublishMs = 0L
    }

    fun hasRecentAudio(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val last = lastPublishMs
        return last > 0L && (nowMs - last) <= STALE_AUDIO_MS
    }

    /**
     * Reads the latency-aligned live spectrum snapshot, or `null` if no recent PCM audio
     * has flowed through ExoPlayer's audio sink.
     */
    fun readAlignedSnapshot(nowMs: Long = SystemClock.elapsedRealtime()): SpectrumSnapshot? {
        // Record the read before the staleness check so analysis resumes after an idle period
        lastConsumerReadMs = nowMs
        if (!hasRecentAudio(nowMs)) return null

        val head = writeSeq
        val minValid = validFromSeq
        val available = (head - minValid).coerceIn(0L, (RING_SIZE - 2).toLong()).toInt()
        if (available <= 0) return null

        val targetMs = nowMs - AUDIO_OUTPUT_COMPENSATION_MS
        var bestSeq = -1L
        var bestDiff = Long.MAX_VALUE

        for (i in 0 until available) {
            val s = head - i
            val slot = slots[(s and RING_MASK.toLong()).toInt()]
            val seq1 = slot.seq
            if ((seq1 and 1L) != 0L) continue
            val ts = slot.timestampMs
            if (slot.seq != seq1) continue

            val diff = abs(ts - targetMs)
            if (diff < bestDiff) {
                bestDiff = diff
                bestSeq = s
            }
            if (ts <= targetMs) break
        }

        val chosenSeq = if (bestSeq >= 0L) bestSeq else head
        return copySlotSafely(chosenSeq) ?: copySlotSafely(head)
    }

    private fun copySlotSafely(seqNumber: Long): SpectrumSnapshot? {
        val slot = slots[(seqNumber and RING_MASK.toLong()).toInt()]
        repeat(2) {
            val seq1 = slot.seq
            if ((seq1 and 1L) != 0L) return@repeat
            val levelsCopy = FloatArray(BAND_COUNT)
            slot.levels.copyInto(levelsCopy)
            val bass = slot.bass
            val mid = slot.mid
            val treble = slot.treble
            val rms = slot.rms
            val ts = slot.timestampMs
            if (slot.seq == seq1) {
                return SpectrumSnapshot(
                    levels = levelsCopy,
                    bass = bass,
                    mid = mid,
                    treble = treble,
                    rms = rms,
                    timestampMs = ts
                )
            }
        }
        return null
    }
}

/**
 * Bit-perfect pass-through Media3 [BaseAudioProcessor] installed into ExoPlayer's
 * `DefaultAudioSink` inside [SunPlaybackService].
 *
 * Inspects decoded PCM samples (8/16/24/32-bit integer little/big-endian or 32-bit float,
 * any channel count) without modifying a single output byte and with zero per-buffer heap
 * allocations on the audio thread, computing a real-time 1024-point FFT spectrum published
 * to [SunAudioSpectrumBus].
 */
@OptIn(UnstableApi::class)
class SunSpectrumAudioProcessor : BaseAudioProcessor() {

    private val analyzer = AudioSpectrumAnalyzer(fftSize = 1024, radialBandCount = 64)
    private var monoScratch = FloatArray(2048)
    private var hadActiveConsumer = false
    private var lastFrameEndMs: Long = 0L
    private var burstBaseMs: Long = 0L
    private var burstHopMs: Double = 11.6
    private var burstHopsPublished: Int = 0

    // Pre-allocated callback avoids lambda/IntRef allocation on the real-time audio thread
    private val hopPublisher: (Int) -> Unit = { hopIdx ->
        val ts = burstBaseMs + (hopIdx * burstHopMs).toLong()
        SunAudioSpectrumBus.publishFrom(analyzer, ts)
        burstHopsPublished = hopIdx + 1
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val supported = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_8BIT,
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_16BIT_BIG_ENDIAN,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN,
            C.ENCODING_PCM_FLOAT -> inputAudioFormat.channelCount > 0 && inputAudioFormat.sampleRate > 0
            else -> false
        }
        if (!supported) return AudioFormat.NOT_SET
        analyzer.configure(inputAudioFormat.sampleRate)
        SunAudioSpectrumBus.clear()
        hadActiveConsumer = false
        lastFrameEndMs = 0L
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        // 1. Tap the incoming PCM buffer in-place (saving/restoring position & byte order, zero allocations)
        val nowMs = SystemClock.elapsedRealtime()
        val hasConsumer = SunAudioSpectrumBus.hasActiveConsumer(nowMs)
        if (hasConsumer) {
            if (!hadActiveConsumer) {
                analyzer.reset()
                lastFrameEndMs = 0L
                hadActiveConsumer = true
            }
            val origPos = inputBuffer.position()
            val origOrder = inputBuffer.order()
            try {
                extractAndAnalyze(inputBuffer, inputAudioFormat, nowMs)
            } finally {
                inputBuffer.order(origOrder)
                inputBuffer.position(origPos)
            }
        } else if (hadActiveConsumer) {
            hadActiveConsumer = false
            lastFrameEndMs = 0L
        }

        // 2. Pass PCM bytes through completely unchanged for lossless audio output
        val out = replaceOutputBuffer(remaining)
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() {
        analyzer.reset()
        SunAudioSpectrumBus.clear()
        hadActiveConsumer = false
        lastFrameEndMs = 0L
    }

    override fun onReset() {
        analyzer.reset()
        SunAudioSpectrumBus.clear()
        hadActiveConsumer = false
        lastFrameEndMs = 0L
    }

    private fun extractAndAnalyze(buf: ByteBuffer, format: AudioFormat, nowMs: Long) {
        val channels = format.channelCount.coerceAtLeast(1)
        val bytesPerSample = when (format.encoding) {
            C.ENCODING_PCM_8BIT -> 1
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 2
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        val frameBytes = bytesPerSample * channels
        val frameCount = buf.remaining() / frameBytes
        if (frameCount <= 0) return

        if (monoScratch.size < frameCount) {
            monoScratch = FloatArray(frameCount)
        }
        val invChannels = 1f / channels.toFloat()

        when (format.encoding) {
            C.ENCODING_PCM_16BIT -> {
                buf.order(ByteOrder.LITTLE_ENDIAN)
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        sum += buf.short / 32_768f
                    }
                    monoScratch[f] = sum * invChannels
                }
            }
            C.ENCODING_PCM_16BIT_BIG_ENDIAN -> {
                buf.order(ByteOrder.BIG_ENDIAN)
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        sum += buf.short / 32_768f
                    }
                    monoScratch[f] = sum * invChannels
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                buf.order(ByteOrder.LITTLE_ENDIAN)
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        val s = buf.float
                        if (s.isFinite()) {
                            sum += s.coerceIn(-1f, 1f)
                        }
                    }
                    monoScratch[f] = sum * invChannels
                }
            }
            C.ENCODING_PCM_24BIT -> {
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        val b0 = buf.get().toInt() and 0xFF
                        val b1 = buf.get().toInt() and 0xFF
                        val b2 = buf.get().toInt() // signed MSB
                        val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                        sum += sample24 / 8_388_608f
                    }
                    monoScratch[f] = sum * invChannels
                }
            }
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        val b2 = buf.get().toInt() // signed MSB
                        val b1 = buf.get().toInt() and 0xFF
                        val b0 = buf.get().toInt() and 0xFF
                        val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                        sum += sample24 / 8_388_608f
                    }
                    monoScratch[f] = sum * invChannels
                }
            }
            C.ENCODING_PCM_32BIT -> {
                buf.order(ByteOrder.LITTLE_ENDIAN)
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        sum += buf.int / 2_147_483_648f
                    }
                    monoScratch[f] = sum * invChannels
                }
            }
            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> {
                buf.order(ByteOrder.BIG_ENDIAN)
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        sum += buf.int / 2_147_483_648f
                    }
                    monoScratch[f] = sum * invChannels
                }
            }
            C.ENCODING_PCM_8BIT -> {
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        val unsigned = buf.get().toInt() and 0xFF
                        sum += (unsigned - 128) / 128f
                    }
                    monoScratch[f] = sum * invChannels
                }
            }
            else -> return
        }

        // Spread burst refill hops monotonically across the latency ring
        val baseNowMs = if (lastFrameEndMs > 0L && nowMs < lastFrameEndMs && (lastFrameEndMs - nowMs) < 350L) {
            lastFrameEndMs
        } else {
            nowMs
        }
        burstBaseMs = baseNowMs
        burstHopMs = analyzer.hopDurationMs
        burstHopsPublished = 0

        analyzer.pushMonoSamples(monoScratch, frameCount, hopPublisher)
        if (burstHopsPublished > 0) {
            lastFrameEndMs = baseNowMs + (burstHopsPublished * burstHopMs).toLong()
        }
    }
}
