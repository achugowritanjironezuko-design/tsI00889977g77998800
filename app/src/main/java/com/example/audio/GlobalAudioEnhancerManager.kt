package com.example.audio

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import androidx.annotation.RequiresApi
import com.example.data.model.GlobalAudioEnhancerState
import com.example.data.model.GlobalDspPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * System-wide Hi-Fi audio processor attached to Android's global output mix (session 0),
 * delivering real-time mastering EQ, vocal clarity, multi-band coherence, loudness headroom,
 * and zero-clipping brickwall limiter across YouTube, YouTube Music, Samsung Music, Spotify,
 * and every other media app playing through the USB DAC or headphones.
 *
 * Automatically bypasses cleanly when Bit-Perfect Direct USB mode is active.
 */
class GlobalAudioEnhancerManager {

    private val lock = Any()
    private var dynamicsProcessing: Any? = null
    private var fallbackEqualizer: Equalizer? = null
    private var fallbackLoudness: LoudnessEnhancer? = null

    private var currentSessionId: Int = 0
    private var currentPreset: GlobalDspPreset = GlobalDspPreset.HIFI_STUDIO
    private var currentPreampDb: Float = 0.0f
    private var currentEnabled: Boolean = true
    private var currentBypassed: Boolean = false

    private val _state = MutableStateFlow(GlobalAudioEnhancerState())
    val state: StateFlow<GlobalAudioEnhancerState> = _state.asStateFlow()

    fun applySettings(
        enabled: Boolean,
        preset: GlobalDspPreset,
        preampGainDb: Float,
        bypassedForBitPerfect: Boolean,
        sessionId: Int = 0
    ) {
        val clampedGain = preampGainDb.coerceIn(-6.0f, 6.0f)
        synchronized(lock) {
            currentEnabled = enabled
            currentPreset = preset
            currentPreampDb = clampedGain
            currentBypassed = bypassedForBitPerfect

            if (bypassedForBitPerfect) {
                disableEffectsLocked()
                _state.value = GlobalAudioEnhancerState(
                    isEnabled = enabled,
                    isAttached = false,
                    isBypassedForBitPerfect = true,
                    activePreset = preset,
                    preampGainDb = clampedGain,
                    backendLabel = "Bypassed (Bit-Perfect USB Direct)",
                    targetSessionId = sessionId
                )
                return
            }

            if (!enabled) {
                disableEffectsLocked()
                _state.value = GlobalAudioEnhancerState(
                    isEnabled = false,
                    isAttached = false,
                    isBypassedForBitPerfect = false,
                    activePreset = preset,
                    preampGainDb = clampedGain,
                    backendLabel = "Global Hi-Fi Engine Off",
                    targetSessionId = sessionId
                )
                return
            }

            if (currentSessionId != sessionId) {
                releaseEffectsLocked()
                currentSessionId = sessionId
            }

            val attachedBackend = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                attachOrUpdateDynamicsProcessingLocked(sessionId, preset, clampedGain)
                    ?: attachOrUpdateLegacyEffectsLocked(sessionId, preset, clampedGain)
            } else {
                attachOrUpdateLegacyEffectsLocked(sessionId, preset, clampedGain)
            }

            _state.value = GlobalAudioEnhancerState(
                isEnabled = true,
                isAttached = attachedBackend != null,
                isBypassedForBitPerfect = false,
                activePreset = preset,
                preampGainDb = clampedGain,
                backendLabel = attachedBackend
                    ?: "Shared Audio HAL (ROM blocked global session #0 DSP)",
                targetSessionId = sessionId
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun attachOrUpdateDynamicsProcessingLocked(
        sessionId: Int,
        preset: GlobalDspPreset,
        preampDb: Float
    ): String? {
        return try {
            val bandCount = GlobalDspPreset.BAND_FREQUENCIES_HZ.size
            val existing = dynamicsProcessing as? DynamicsProcessing
            val dp = existing ?: run {
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true,
                    bandCount,
                    true,
                    2,
                    true,
                    bandCount,
                    true
                )
                    .setPreferredFrameDuration(10.0f)
                    .build()
                DynamicsProcessing(0, sessionId, cfg).also {
                    dynamicsProcessing = it
                }
            }

            // Input headroom + PreEQ
            dp.setInputGainAllChannelsTo(preampDb)

            val freqs = GlobalDspPreset.BAND_FREQUENCIES_HZ
            val gains = preset.eqGainsDb
            for (i in 0 until bandCount) {
                val preBand = DynamicsProcessing.EqBand(true, freqs[i], 0.0f)
                dp.setPreEqBandAllChannelsTo(i, preBand)

                val gain = gains.getOrElse(i) { 0.0f }
                val postBand = DynamicsProcessing.EqBand(true, freqs[i], gain)
                dp.setPostEqBandAllChannelsTo(i, postBand)
            }

            // Gentle 2-band MBC glue to enrich YouTube / YT Music dynamic punch without pumping
            val lowMbc = DynamicsProcessing.MbcBand(
                /* enabled = */ preset != GlobalDspPreset.FLAT_REFERENCE,
                /* cutoffFrequency = */ 260f,
                /* attackTime = */ 12f,
                /* releaseTime = */ 110f,
                /* ratio = */ preset.mbcRatio,
                /* threshold = */ preset.mbcThresholdDb,
                /* kneeWidth = */ 4f,
                /* noiseGateThreshold = */ -90f,
                /* expanderRatio = */ 1.0f,
                /* preGain = */ 0f,
                /* postGain = */ 0f
            )
            val highMbc = DynamicsProcessing.MbcBand(
                /* enabled = */ preset != GlobalDspPreset.FLAT_REFERENCE,
                /* cutoffFrequency = */ 18000f,
                /* attackTime = */ 8f,
                /* releaseTime = */ 80f,
                /* ratio = */ preset.mbcRatio,
                /* threshold = */ preset.mbcThresholdDb,
                /* kneeWidth = */ 4f,
                /* noiseGateThreshold = */ -90f,
                /* expanderRatio = */ 1.0f,
                /* preGain = */ 0f,
                /* postGain = */ 0f
            )
            dp.setMbcBandAllChannelsTo(0, lowMbc)
            dp.setMbcBandAllChannelsTo(1, highMbc)

            // Protective brickwall limiter prevents DAC intersample clipping when EQ/Preamp is boosted
            val limiter = DynamicsProcessing.Limiter(
                /* inUse = */ true,
                /* enabled = */ true,
                /* linkGroup = */ 0,
                /* attackTime = */ 1.0f,
                /* releaseTime = */ 60.0f,
                /* ratio = */ 10.0f,
                /* threshold = */ -0.5f,
                /* postGain = */ 0.0f
            )
            dp.setLimiterAllChannelsTo(limiter)
            dp.enabled = true

            val modeNote = if (sessionId == 0) "All Apps Mix #0" else "Session #$sessionId"
            "DynamicsProcessing 10-Band Hi-Fi + Limiter ($modeNote)"
        } catch (_: Throwable) {
            runCatching { (dynamicsProcessing as? DynamicsProcessing)?.release() }
            dynamicsProcessing = null
            null
        }
    }

    private fun attachOrUpdateLegacyEffectsLocked(
        sessionId: Int,
        preset: GlobalDspPreset,
        preampDb: Float
    ): String? {
        return try {
            val eq = fallbackEqualizer ?: Equalizer(0, sessionId).also { fallbackEqualizer = it }
            val numBands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val minMb = range.getOrElse(0) { (-1500).toShort() }.toInt()
            val maxMb = range.getOrElse(1) { 1500.toShort() }.toInt()

            for (b in 0 until numBands) {
                val centerHz = eq.getCenterFreq(b.toShort()) / 1000.0
                val targetDb = interpolatePresetGainDb(preset.eqGainsDb, centerHz)
                val targetMb = (targetDb * 100.0).toInt().coerceIn(minMb, maxMb).toShort()
                eq.setBandLevel(b.toShort(), targetMb)
            }
            eq.enabled = true

            if (preampDb > 0.1f) {
                runCatching {
                    val loud = fallbackLoudness ?: LoudnessEnhancer(sessionId).also { fallbackLoudness = it }
                    loud.setTargetGain((preampDb * 100f).toInt().coerceIn(0, 600))
                    loud.enabled = true
                }
            } else {
                runCatching { fallbackLoudness?.enabled = false }
            }

            val modeNote = if (sessionId == 0) "All Apps Mix #0" else "Session #$sessionId"
            "System Equalizer + Loudness ($modeNote)"
        } catch (_: Throwable) {
            releaseEffectsLocked()
            null
        }
    }

    private fun disableEffectsLocked() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { (dynamicsProcessing as? DynamicsProcessing)?.enabled = false }
        }
        runCatching { fallbackEqualizer?.enabled = false }
        runCatching { fallbackLoudness?.enabled = false }
    }

    private fun releaseEffectsLocked() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { (dynamicsProcessing as? DynamicsProcessing)?.release() }
            dynamicsProcessing = null
        }
        runCatching { fallbackEqualizer?.release() }
        fallbackEqualizer = null
        runCatching { fallbackLoudness?.release() }
        fallbackLoudness = null
    }

    fun release() {
        synchronized(lock) {
            releaseEffectsLocked()
        }
    }

    companion object {
        fun interpolatePresetGainDb(gains: List<Float>, freqHz: Double): Float {
            val bands = GlobalDspPreset.BAND_FREQUENCIES_HZ
            if (gains.isEmpty()) return 0f
            if (freqHz <= bands.first()) return gains.first()
            if (freqHz >= bands.last()) return gains.lastOrNull() ?: 0f
            for (i in 0 until bands.lastIndex) {
                val f0 = bands[i].toDouble()
                val f1 = bands[i + 1].toDouble()
                if (freqHz in f0..f1) {
                    val t = ((freqHz - f0) / (f1 - f0)).toFloat().coerceIn(0f, 1f)
                    val g0 = gains.getOrElse(i) { 0f }
                    val g1 = gains.getOrElse(i + 1) { g0 }
                    return g0 + (g1 - g0) * t
                }
            }
            return 0f
        }
    }
}
