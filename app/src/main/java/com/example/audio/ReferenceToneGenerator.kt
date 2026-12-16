package com.example.audio

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import com.example.data.model.SignalLabState
import com.example.data.model.TestToneType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.random.Random

class ReferenceToneGenerator(private val usbDacManager: UsbDacManager) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var playJob: Job? = null
    private val generationCounter = AtomicLong(0L)

    private val _state = MutableStateFlow(SignalLabState())
    val state: StateFlow<SignalLabState> = _state.asStateFlow()

    fun selectTone(tone: TestToneType) {
        val wasPlaying = _state.value.isPlaying
        _state.value = _state.value.copy(selectedTone = tone)
        if (wasPlaying) {
            start()
        }
    }

    fun selectSampleRate(rateHz: Int) {
        val wasPlaying = _state.value.isPlaying
        _state.value = _state.value.copy(sampleRateHz = rateHz)
        if (wasPlaying) {
            start()
        }
    }

    fun selectBitDepth(bits: Int) {
        val wasPlaying = _state.value.isPlaying
        _state.value = _state.value.copy(bitDepthBits = bits)
        if (wasPlaying) {
            start()
        }
    }

    fun togglePlayback(preferredDevice: AudioDeviceInfo?, useBitPerfect: Boolean) {
        if (_state.value.isPlaying) {
            stop()
        } else {
            start(preferredDevice, useBitPerfect)
        }
    }

    fun start(
        preferredDevice: AudioDeviceInfo? = usbDacManager.getSelectedAudioDeviceInfo(),
        useBitPerfect: Boolean = false
    ) {
        val gen = generationCounter.incrementAndGet()
        val previousJob = playJob
        previousJob?.cancel()

        val reqRate = _state.value.sampleRateHz
        val reqBits = _state.value.bitDepthBits
        val tone = _state.value.selectedTone

        playJob = scope.launch {
            runCatching { previousJob?.join() }
            if (gen != generationCounter.get()) return@launch
            var track: AudioTrack? = null
            try {
                val negotiatedRate = usbDacManager.negotiateHardwareSampleRate(reqRate, reqRate)
                val candidateRates = listOf(reqRate, negotiatedRate, 192000, 96000, 48000)
                    .filter { it in 8000..384000 }
                    .distinct()

                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()

                var actualRate = negotiatedRate
                var encoding = AudioFormat.ENCODING_PCM_16BIT

                for (tryRate in candidateRates) {
                    val bpLocked = if (useBitPerfect) {
                        usbDacManager.configureBitPerfectMixer(true, tryRate, reqBits)
                    } else {
                        false
                    }
                    val bpEncoding = if (bpLocked) usbDacManager.getActiveBitPerfectEncoding() else 0
                    val encodingsToTry = candidateEncodings(tryRate, reqBits, bpEncoding)
                    val probeRate = tryRate.coerceAtMost(192000)

                    for (tryEncoding in encodingsToTry) {
                        val rawMin = AudioTrack.getMinBufferSize(
                            probeRate,
                            AudioFormat.CHANNEL_OUT_STEREO,
                            tryEncoding
                        )
                        val scaledMin = if (rawMin > 0 && tryRate > probeRate) {
                            (rawMin * (tryRate / probeRate.toDouble())).toInt()
                        } else {
                            rawMin
                        }
                        val minBytes = (if (scaledMin > 0) scaledMin else 8192).coerceAtLeast(4096)

                        val built = runCatching {
                            val format = AudioFormat.Builder()
                                .setSampleRate(tryRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                .setEncoding(tryEncoding)
                                .build()
                            AudioTrack.Builder()
                                .setAudioAttributes(attrs)
                                .setAudioFormat(format)
                                .setBufferSizeInBytes((minBytes * 2).coerceAtLeast(8192))
                                .setTransferMode(AudioTrack.MODE_STREAM)
                                .build()
                        }.getOrNull()

                        if (built != null && built.state == AudioTrack.STATE_INITIALIZED) {
                            track = built
                            actualRate = tryRate
                            encoding = tryEncoding
                            break
                        } else {
                            runCatching { built?.release() }
                        }
                    }
                    if (track != null) break
                }

                val activeTrack = track
                if (activeTrack == null || activeTrack.state != AudioTrack.STATE_INITIALIZED) {
                    if (gen == generationCounter.get()) {
                        _state.value = _state.value.copy(
                            isPlaying = false,
                            statusMessage = "Audio hardware rejected ${formatRate(reqRate)} initialization"
                        )
                    }
                    return@launch
                }

                runCatching {
                    preferredDevice?.let { dev ->
                        activeTrack.setPreferredDevice(dev)
                    }
                }

                val encLabel = when (encoding) {
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> "24-bit Packed"
                    AudioFormat.ENCODING_PCM_32BIT -> "32-bit PCM"
                    AudioFormat.ENCODING_PCM_FLOAT -> "32-bit Float"
                    else -> "16-bit PCM"
                }

                val rateNote = if (actualRate != reqRate) {
                    " (HAL locked ${formatRate(actualRate)})"
                } else {
                    ""
                }

                _state.value = _state.value.copy(
                    isPlaying = true,
                    actualTrackSampleRateHz = activeTrack.sampleRate,
                    actualEncodingLabel = encLabel,
                    bufferSizeFrames = activeTrack.bufferSizeInFrames,
                    underrunCount = 0,
                    statusMessage = "Streaming ${tone.label} @ ${formatRate(activeTrack.sampleRate)} ($encLabel)$rateNote"
                )

                activeTrack.play()

                val framesPerChunk = (actualRate / 25).coerceIn(512, 16384)
                var sampleIndex = 0L
                val floatBuf = FloatArray(framesPerChunk * 2)
                val shortBuf = ShortArray(framesPerChunk * 2)
                val byte24Buf = ByteArray(framesPerChunk * 2 * 3)
                val byte32Buf = ByteArray(framesPerChunk * 2 * 4)

                var prevRand = 0f
                val lrPeriodSamples = actualRate.toLong() * 2L // 2 sec cycle

                while (isActive && gen == generationCounter.get()) {
                    for (f in 0 until framesPerChunk) {
                        val t = sampleIndex.toDouble() / actualRate.toDouble()
                        val (left, right) = when (tone) {
                            TestToneType.SINE_1KHZ -> {
                                val s = (0.5 * sin(2.0 * PI * 1000.0 * t)).toFloat()
                                s to s
                            }
                            TestToneType.SINE_440HZ -> {
                                val s = (0.5 * sin(2.0 * PI * 440.0 * t)).toFloat()
                                s to s
                            }
                            TestToneType.LOG_SWEEP -> {
                                val f0 = 20.0
                                val f1 = (actualRate * 0.44).coerceAtMost(20000.0)
                                val k = ln(f1 / f0) / 6.0
                                val phase = 2.0 * PI * f0 * ((exp(k * (t % 6.0)) - 1.0) / k)
                                val s = (0.45 * sin(phase)).toFloat()
                                s to s
                            }
                            TestToneType.LR_POLARITY -> {
                                val pos = sampleIndex % lrPeriodSamples
                                val s = (0.5 * sin(2.0 * PI * 800.0 * t)).toFloat()
                                if (pos < actualRate) (s to 0f) else (0f to s)
                            }
                            TestToneType.DITHER_NOISE -> {
                                val r1 = Random.nextFloat() - 0.5f
                                val tpdf = (r1 - prevRand) * 0.001f // -60 dBFS TPDF dither
                                prevRand = r1
                                tpdf to tpdf
                            }
                        }
                        val idx = f * 2
                        floatBuf[idx] = left
                        floatBuf[idx + 1] = right
                        sampleIndex++
                    }

                    val writeResult = when (encoding) {
                        AudioFormat.ENCODING_PCM_FLOAT -> {
                            activeTrack.write(floatBuf, 0, floatBuf.size, AudioTrack.WRITE_BLOCKING)
                        }
                        AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                            for (i in floatBuf.indices) {
                                val v = (floatBuf[i].coerceIn(-1f, 1f) * 8388607f).toInt()
                                val bIdx = i * 3
                                byte24Buf[bIdx] = (v and 0xFF).toByte()
                                byte24Buf[bIdx + 1] = ((v ushr 8) and 0xFF).toByte()
                                byte24Buf[bIdx + 2] = ((v ushr 16) and 0xFF).toByte()
                            }
                            activeTrack.write(byte24Buf, 0, byte24Buf.size, AudioTrack.WRITE_BLOCKING)
                        }
                        AudioFormat.ENCODING_PCM_32BIT -> {
                            for (i in floatBuf.indices) {
                                val v = (floatBuf[i].coerceIn(-1f, 1f) * 2147483647.0).toInt()
                                val bIdx = i * 4
                                byte32Buf[bIdx] = (v and 0xFF).toByte()
                                byte32Buf[bIdx + 1] = ((v ushr 8) and 0xFF).toByte()
                                byte32Buf[bIdx + 2] = ((v ushr 16) and 0xFF).toByte()
                                byte32Buf[bIdx + 3] = ((v ushr 24) and 0xFF).toByte()
                            }
                            activeTrack.write(byte32Buf, 0, byte32Buf.size, AudioTrack.WRITE_BLOCKING)
                        }
                        else -> {
                            for (i in floatBuf.indices) {
                                shortBuf[i] = (floatBuf[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                            }
                            activeTrack.write(shortBuf, 0, shortBuf.size, AudioTrack.WRITE_BLOCKING)
                        }
                    }

                    if (writeResult < 0) {
                        if (gen == generationCounter.get()) {
                            _state.value = _state.value.copy(
                                statusMessage = "Audio output interrupted (code $writeResult)"
                            )
                        }
                        break
                    }

                    if (gen == generationCounter.get()) {
                        _state.value = _state.value.copy(underrunCount = activeTrack.underrunCount)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generationCounter.get()) {
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        statusMessage = "Hardware rejected stream: ${e.message ?: "Unsupported format"}"
                    )
                }
            } finally {
                try {
                    track?.stop()
                } catch (_: Exception) {
                }
                try {
                    track?.release()
                } catch (_: Exception) {
                }
                if (gen == generationCounter.get()) {
                    _state.value = _state.value.copy(isPlaying = false)
                }
            }
        }
    }

    fun stop() {
        generationCounter.incrementAndGet()
        playJob?.cancel()
        playJob = null
        _state.value = _state.value.copy(
            isPlaying = false,
            statusMessage = "Signal generator stopped"
        )
    }

    private fun candidateEncodings(
        rateHz: Int,
        reqBits: Int,
        bitPerfectEncoding: Int = 0
    ): List<Int> {
        val base = when (reqBits) {
            24 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(
                    AudioFormat.ENCODING_PCM_24BIT_PACKED,
                    AudioFormat.ENCODING_PCM_32BIT,
                    AudioFormat.ENCODING_PCM_FLOAT,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            } else {
                listOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT)
            }
            32 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(
                    AudioFormat.ENCODING_PCM_32BIT,
                    AudioFormat.ENCODING_PCM_24BIT_PACKED,
                    AudioFormat.ENCODING_PCM_FLOAT,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            } else {
                listOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT)
            }
            33 -> listOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT)
            else -> listOf(AudioFormat.ENCODING_PCM_16BIT)
        }
        val prioritized = if (bitPerfectEncoding > 0) {
            (listOf(bitPerfectEncoding) + base).distinct()
        } else {
            base
        }
        val openable = prioritized.filter { usbDacManager.canOpenAudioTrack(rateHz, it) }
        return (openable + prioritized).distinct()
    }

    private fun formatRate(rateHz: Int): String {
        val khz = rateHz / 1000.0
        return if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format(Locale.US, "%.1f kHz", khz)
    }
}
