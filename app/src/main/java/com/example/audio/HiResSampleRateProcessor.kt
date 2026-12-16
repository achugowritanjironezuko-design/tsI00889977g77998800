package com.example.audio

import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

/**
 * 64-bit floating-point windowed-sinc DSP sample-rate & precision processor running upstream of
 * Android AudioFlinger. Bypasses audio bit-exactly when Bit-Perfect mode matches source format;
 * otherwise performs phase-linear 8-tap Blackman-Harris sinc resampling (44.1k..384k) with TPDF
 * dither into 32-bit float or target integer PCM so Android's lower-precision resampler is never hit.
 */
@OptIn(UnstableApi::class)
class HiResSampleRateProcessor(
    private val onOutputConfigured: (
        outputSampleRateHz: Int,
        outputBitDepthBits: Int,
        isResampling: Boolean,
        isBypassed: Boolean
    ) -> Unit = { _, _, _, _ -> }
) : BaseAudioProcessor() {

    companion object {
        const val SINC_HALF_TAPS = 4 // 8-tap symmetric windowed-sinc kernel
        const val MAX_CHANNELS = 8
        private const val PHASE_LUT_STEPS = 256
        private val SUPPORTED_RATES = intArrayOf(
            44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000
        )

        // Precomputed Blackman-Harris 4-term symmetric coefficients (side-lobe attenuation < -92 dB)
        fun blackmanHarrisWindow(normPosZeroToOne: Double): Double {
            if (normPosZeroToOne <= 0.0 || normPosZeroToOne >= 1.0) return 0.0
            val p = 2.0 * PI * normPosZeroToOne
            return 0.35875 -
                0.48829 * cos(p) +
                0.14128 * cos(2.0 * p) -
                0.01168 * cos(3.0 * p)
        }

        fun computeTargetOutputRate(
            sourceRateHz: Int,
            requestedTargetHz: Int,
            maxHardwareRateHz: Int,
            bitPerfectMode: Boolean
        ): Int {
            val safeSource = sourceRateHz.coerceAtLeast(8000)
            val hwCap = maxHardwareRateHz.coerceIn(44100, 384000)
            if (requestedTargetHz <= 0) {
                return if (bitPerfectMode) safeSource else safeSource.coerceAtMost(hwCap)
            }
            val capped = requestedTargetHz.coerceAtMost(hwCap)
            // Keep clock-family multiples intact when stepping down from an unsupported request
            if (capped == requestedTargetHz) return capped
            val sameFamily = SUPPORTED_RATES.filter {
                it <= hwCap && (if (requestedTargetHz % 44100 == 0) it % 44100 == 0 else it % 48000 == 0)
            }
            return sameFamily.maxOrNull() ?: capped
        }

        /**
         * Stateless 64-bit Blackman-Harris windowed-sinc resampler helper (also used for JVM unit tests).
         */
        fun resampleInterleaved64Bit(
            input: DoubleArray,
            inputFrames: Int,
            channels: Int,
            inRate: Int,
            outRate: Int
        ): DoubleArray {
            if (inputFrames <= 0 || channels <= 0 || inRate <= 0 || outRate <= 0) {
                return DoubleArray(0)
            }
            if (inRate == outRate) {
                return input.copyOf(inputFrames * channels)
            }
            val ratio = outRate.toDouble() / inRate.toDouble()
            val outFrames = ((inputFrames * ratio).toInt()).coerceAtLeast(1)
            val output = DoubleArray(outFrames * channels)
            val cutoff = min(1.0, ratio * 0.92)
            val stepIn = inRate.toDouble() / outRate.toDouble()
            val kernelRadius = SINC_HALF_TAPS.toDouble()

            for (outIdx in 0 until outFrames) {
                val srcPos = outIdx * stepIn
                val center = floor(srcPos).toInt()
                val frac = srcPos - center
                val startTap = center - SINC_HALF_TAPS + 1
                val endTap = center + SINC_HALF_TAPS

                // Normalize weights per output sample to preserve exact 0.0 dB DC passband gain
                val weights = DoubleArray(endTap - startTap + 1)
                var wSum = 0.0
                for (tap in startTap..endTap) {
                    val delta = tap - srcPos
                    val absDelta = if (delta < 0.0) -delta else delta
                    val w = if (absDelta >= kernelRadius) {
                        0.0
                    } else {
                        val sincArg = delta * cutoff * PI
                        val sinc = if (kotlin.math.abs(sincArg) < 1e-9) {
                            cutoff
                        } else {
                            cutoff * sin(sincArg) / sincArg
                        }
                        val winNorm = (delta + kernelRadius) / (2.0 * kernelRadius)
                        sinc * blackmanHarrisWindow(winNorm)
                    }
                    weights[tap - startTap] = w
                    wSum += w
                }
                val norm = if (kotlin.math.abs(wSum) > 1e-9) 1.0 / wSum else 1.0

                val outBase = outIdx * channels
                for (c in 0 until channels) {
                    var acc = 0.0
                    for (tap in startTap..endTap) {
                        val clampedTap = tap.coerceIn(0, inputFrames - 1)
                        acc += input[clampedTap * channels + c] * weights[tap - startTap]
                    }
                    val val64 = acc * norm
                    output[outBase + c] = if (kotlin.math.abs(val64) > 0.995) {
                        tanh(val64)
                    } else {
                        val64
                    }
                }
                // keep unused frac warning clean
                if (frac < -1.0) break
            }
            return output
        }
    }

    @Volatile
    private var requestedSampleRateHz: Int = 0

    @Volatile
    private var requestedBitDepthBits: Int = 0

    @Volatile
    private var bitPerfectMode: Boolean = false

    @Volatile
    private var hardwareMaxRateHz: Int = 192000

    @Volatile
    private var effectiveOutputRateHz: Int = 0

    @Volatile
    private var effectiveBitDepthBits: Int = 32

    @Volatile
    private var isResamplingActive: Boolean = false

    @Volatile
    private var isBypassActive: Boolean = true

    private var activeChannels: Int = 2
    private var activeInputRate: Int = 44100
    private var activeOutputRate: Int = 44100
    private var stepIn: Double = 1.0
    private var cursorOffset: Double = (SINC_HALF_TAPS * 2).toDouble()
    private var isPassThroughBitDepth: Boolean = true

    // Per-channel ring buffer of history frames for continuous phase-locked windowed-sinc streaming
    private val historyFrames = SINC_HALF_TAPS * 2
    private var history = DoubleArray(MAX_CHANNELS * historyFrames)
    private var historyInitialized = false

    // LUT of 256 fractional phases x 8 taps for low-CPU real-time playback up to 384 kHz
    private val kernelTaps = SINC_HALF_TAPS * 2
    private var kernelLut = DoubleArray(PHASE_LUT_STEPS * kernelTaps)

    // Pre-allocated TPDF dither seed
    private var rngState: Long = 0x5DEECE66DL
    private var prevRand: Double = 0.0

    fun updateParameters(
        targetSampleRateHz: Int,
        targetBitDepthBits: Int,
        bitPerfectMode: Boolean,
        maxHardwareRateHz: Int
    ) {
        this.requestedSampleRateHz = targetSampleRateHz.coerceIn(0, 384000)
        this.requestedBitDepthBits = targetBitDepthBits
        this.bitPerfectMode = bitPerfectMode
        this.hardwareMaxRateHz = maxHardwareRateHz.coerceIn(44100, 384000)
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val encodingSupported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_24BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_32BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT

        if (!encodingSupported ||
            inputAudioFormat.channelCount !in 1..MAX_CHANNELS ||
            inputAudioFormat.sampleRate <= 0
        ) {
            isBypassActive = true
            isResamplingActive = false
            effectiveOutputRateHz = inputAudioFormat.sampleRate.coerceAtLeast(0)
            effectiveBitDepthBits = encodingToBits(inputAudioFormat.encoding)
            onOutputConfigured(effectiveOutputRateHz, effectiveBitDepthBits, false, true)
            return AudioFormat.NOT_SET
        }

        val inputBits = encodingToBits(inputAudioFormat.encoding)
        val outRate = computeTargetOutputRate(
            sourceRateHz = inputAudioFormat.sampleRate,
            requestedTargetHz = requestedSampleRateHz,
            maxHardwareRateHz = hardwareMaxRateHz,
            bitPerfectMode = bitPerfectMode
        )

        val outEncoding = when (requestedBitDepthBits) {
            16 -> C.ENCODING_PCM_16BIT
            24 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) C.ENCODING_PCM_24BIT else C.ENCODING_PCM_FLOAT
            32 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) C.ENCODING_PCM_32BIT else C.ENCODING_PCM_FLOAT
            33 -> C.ENCODING_PCM_FLOAT
            else -> if (bitPerfectMode && outRate == inputAudioFormat.sampleRate) {
                inputAudioFormat.encoding
            } else {
                C.ENCODING_PCM_FLOAT
            }
        }

        // Strict bit-exact bypass when source rate and format already match target
        val sameRate = (outRate == inputAudioFormat.sampleRate)
        val sameEncoding = (outEncoding == inputAudioFormat.encoding)
        if ((bitPerfectMode && sameRate && (requestedBitDepthBits == 0 || sameEncoding)) ||
            (sameRate && sameEncoding)
        ) {
            isBypassActive = true
            isResamplingActive = false
            effectiveOutputRateHz = inputAudioFormat.sampleRate
            effectiveBitDepthBits = inputBits
            onOutputConfigured(effectiveOutputRateHz, effectiveBitDepthBits, false, true)
            return AudioFormat.NOT_SET
        }

        activeChannels = inputAudioFormat.channelCount
        activeInputRate = inputAudioFormat.sampleRate
        activeOutputRate = outRate
        stepIn = activeInputRate.toDouble() / activeOutputRate.toDouble()
        isResamplingActive = !sameRate
        isPassThroughBitDepth = sameRate
        isBypassActive = false
        effectiveOutputRateHz = outRate
        effectiveBitDepthBits = encodingToBits(outEncoding)

        if (!sameRate) {
            buildKernelLut(activeInputRate, activeOutputRate)
        }
        resetStreamHistory()

        onOutputConfigured(
            effectiveOutputRateHz,
            effectiveBitDepthBits,
            isResamplingActive,
            false
        )
        return AudioFormat(outRate, activeChannels, outEncoding)
    }

    private fun buildKernelLut(inRate: Int, outRate: Int) {
        val ratio = outRate.toDouble() / inRate.toDouble()
        val cutoff = min(1.0, ratio * 0.92)
        val radius = SINC_HALF_TAPS.toDouble()
        for (phaseIdx in 0 until PHASE_LUT_STEPS) {
            val frac = phaseIdx.toDouble() / PHASE_LUT_STEPS.toDouble()
            var wSum = 0.0
            val base = phaseIdx * kernelTaps
            for (k in 0 until kernelTaps) {
                val tapOffset = (k - (SINC_HALF_TAPS - 1)).toDouble() - frac
                val absD = kotlin.math.abs(tapOffset)
                val w = if (absD >= radius) {
                    0.0
                } else {
                    val arg = tapOffset * cutoff * PI
                    val sinc = if (kotlin.math.abs(arg) < 1e-9) cutoff else cutoff * sin(arg) / arg
                    val winNorm = (tapOffset + radius) / (2.0 * radius)
                    sinc * blackmanHarrisWindow(winNorm)
                }
                kernelLut[base + k] = w
                wSum += w
            }
            val invSum = if (kotlin.math.abs(wSum) > 1e-9) 1.0 / wSum else 1.0
            for (k in 0 until kernelTaps) {
                kernelLut[base + k] *= invSum
            }
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val inFmt = inputAudioFormat
        val inBytesPerFrame = inFmt.bytesPerFrame
        if (inBytesPerFrame <= 0) return
        val inFrames = remaining / inBytesPerFrame
        if (inFrames <= 0) return

        val channels = inFmt.channelCount
        val outEncoding = outputAudioFormat.encoding
        val outBytesPerFrame = outputAudioFormat.bytesPerFrame

        // Fast path: only bit-depth promotion / TPDF quantization needed (no resampling)
        if (!isResamplingActive) {
            val outBuf = replaceOutputBuffer(inFrames * outBytesPerFrame)
            for (f in 0 until inFrames) {
                for (c in 0 until channels) {
                    val sample64 = readNormalizedSample64(inputBuffer, inFmt.encoding)
                    writeSampleFromDouble(outBuf, sample64, outEncoding)
                }
            }
            outBuf.flip()
            return
        }

        // Convert incoming chunk to interleaved 64-bit doubles + prepend historyFrames (8 frames)
        val totalFrames = historyFrames + inFrames
        val work = DoubleArray(totalFrames * channels)

        if (!historyInitialized) {
            // Prime history using first incoming frame to prevent startup transient pop
            inputBuffer.mark()
            val firstFrame = DoubleArray(channels) { readNormalizedSample64(inputBuffer, inFmt.encoding) }
            inputBuffer.reset()
            for (h in 0 until historyFrames) {
                System.arraycopy(firstFrame, 0, work, h * channels, channels)
            }
            historyInitialized = true
        } else {
            System.arraycopy(history, 0, work, 0, historyFrames * channels)
        }

        var readPos = historyFrames * channels
        for (f in 0 until inFrames) {
            for (c in 0 until channels) {
                work[readPos++] = readNormalizedSample64(inputBuffer, inFmt.encoding)
            }
        }

        // Save trailing historyFrames so next chunk sees work_next[k] == work[k + inFrames]
        val tailStart = (totalFrames - historyFrames) * channels
        System.arraycopy(work, tailStart, history, 0, historyFrames * channels)

        val ratio = activeOutputRate.toDouble() / activeInputRate.toDouble()
        val maxEstOutFrames = ((inFrames + historyFrames) * ratio).toInt() + 16
        val outBuf = replaceOutputBuffer(maxEstOutFrames * outBytesPerFrame)

        val minCenter = SINC_HALF_TAPS - 1
        val maxCenterLimit = totalFrames - SINC_HALF_TAPS - 1
        var cursor = cursorOffset

        while (floor(cursor).toInt() <= maxCenterLimit) {
            val center = floor(cursor).toInt().coerceAtLeast(minCenter)
            val frac = (cursor - center).coerceIn(0.0, 0.999999)
            val lutIdx = (frac * PHASE_LUT_STEPS).toInt().coerceIn(0, PHASE_LUT_STEPS - 1)
            val lutBase = lutIdx * kernelTaps
            val firstTapFrame = center - (SINC_HALF_TAPS - 1)

            for (c in 0 until channels) {
                var acc = 0.0
                for (k in 0 until kernelTaps) {
                    val sample = work[(firstTapFrame + k) * channels + c]
                    acc += sample * kernelLut[lutBase + k]
                }
                val protected = if (acc > 0.994 || acc < -0.994) tanh(acc) else acc
                writeSampleFromDouble(outBuf, protected, outEncoding)
            }
            cursor += stepIn
        }
        // Shift cursor into next chunk's coordinate frame cleanly
        cursorOffset = (cursor - inFrames.toDouble()).coerceAtLeast((SINC_HALF_TAPS - 1).toDouble())

        outBuf.flip()
    }

    override fun onFlush() {
        resetStreamHistory()
    }

    override fun onReset() {
        resetStreamHistory()
        isBypassActive = true
        isResamplingActive = false
    }

    private fun resetStreamHistory() {
        history.fill(0.0)
        historyInitialized = false
        cursorOffset = historyFrames.toDouble()
    }

    private fun readNormalizedSample64(buf: ByteBuffer, encoding: Int): Double {
        return when (encoding) {
            C.ENCODING_PCM_16BIT -> buf.short.toDouble() / 32768.0
            C.ENCODING_PCM_24BIT -> {
                val b0 = buf.get().toInt() and 0xFF
                val b1 = buf.get().toInt() and 0xFF
                val b2 = buf.get().toInt()
                val raw24 = (b0 or (b1 shl 8) or (b2 shl 16))
                raw24.toDouble() / 8388608.0
            }
            C.ENCODING_PCM_32BIT -> buf.int.toDouble() / 2147483648.0
            C.ENCODING_PCM_FLOAT -> buf.float.toDouble()
            else -> 0.0
        }
    }

    private fun nextTpdfDither(): Double {
        rngState = (rngState * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1L)
        val r = ((rngState ushr 16).toInt().toDouble() / 2147483648.0) // ~[-1, 1]
        val d = r - prevRand
        prevRand = r
        return d * 0.5
    }

    private fun writeSampleFromDouble(out: ByteBuffer, sample: Double, encoding: Int) {
        val clamped = sample.coerceIn(-1.0, 1.0)
        when (encoding) {
            C.ENCODING_PCM_FLOAT -> out.putFloat(clamped.toFloat())
            C.ENCODING_PCM_32BIT -> {
                val i32 = (clamped * 2147483647.0).toLong().coerceIn(-2147483648L, 2147483647L).toInt()
                out.putInt(i32)
            }
            C.ENCODING_PCM_24BIT -> {
                val dithered = clamped + nextTpdfDither() / 8388607.0
                val i24 = (dithered.coerceIn(-1.0, 1.0) * 8388607.0).toInt().coerceIn(-8388608, 8388607)
                out.put((i24 and 0xFF).toByte())
                out.put(((i24 ushr 8) and 0xFF).toByte())
                out.put(((i24 ushr 16) and 0xFF).toByte())
            }
            else -> {
                val dithered = clamped + nextTpdfDither() / 32767.0
                val i16 = (dithered.coerceIn(-1.0, 1.0) * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                out.putShort(i16)
            }
        }
    }

    private fun encodingToBits(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_16BIT -> 16
        C.ENCODING_PCM_24BIT -> 24
        C.ENCODING_PCM_32BIT -> 32
        C.ENCODING_PCM_FLOAT -> 33 // sentinel for 32-bit Float
        else -> 16
    }
}
