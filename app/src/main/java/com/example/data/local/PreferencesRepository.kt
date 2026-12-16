package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AnimationProfile
import com.example.data.model.DacSettings
import com.example.data.model.GlobalDspPreset
import com.example.data.model.MediaVisualQuality
import com.example.data.model.TargetBitDepth
import com.example.data.model.TargetSampleRate
import com.example.data.model.UiAccentColor
import com.example.data.model.UiDesignStyle
import com.example.data.model.UiIconStyle
import com.example.data.model.UsbBufferPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.meldDataStore: DataStore<Preferences> by preferencesDataStore(name = "meld_audio_prefs")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val EXCLUSIVE_USB = booleanPreferencesKey("exclusive_usb_mode")
        val ALL_APPS_USB_BRIDGE = booleanPreferencesKey("all_apps_usb_bridge")
        val BACKGROUND_SERVICE_ENABLED = booleanPreferencesKey("background_service_enabled")
        val BIT_PERFECT = booleanPreferencesKey("bit_perfect_mode")
        val AUX_HQ_MODE = booleanPreferencesKey("aux_hq_mode")
        val BYPASS_DSP = booleanPreferencesKey("bypass_dsp_bit_perfect")
        val TARGET_SAMPLE_RATE = intPreferencesKey("target_sample_rate_hz")
        val TARGET_BIT_DEPTH = intPreferencesKey("target_bit_depth_bits")
        val USB_BUFFER_MS = intPreferencesKey("usb_buffer_ms")
        val DSD_DOP = booleanPreferencesKey("dsd_over_pcm")
        val GAPLESS = booleanPreferencesKey("gapless_playback")
        val PREFERRED_DEVICE_ID = intPreferencesKey("preferred_device_id")
        val MEDIA_VISUAL_QUALITY = intPreferencesKey("media_visual_quality_height")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val UI_DESIGN_STYLE = stringPreferencesKey("ui_design_style")
        val UI_ACCENT_COLOR = stringPreferencesKey("ui_accent_color")
        val UI_ICON_STYLE = stringPreferencesKey("ui_icon_style")
        val ANIMATION_PROFILE = stringPreferencesKey("animation_profile")
        val DYNAMIC_PILL_ENABLED = booleanPreferencesKey("dynamic_pill_enabled")
        val LIQUID_GLASS_EFFECTS_ENABLED = booleanPreferencesKey("liquid_glass_effects_enabled")
        val ONE_UI_VIEWING_HEADER_ENABLED = booleanPreferencesKey("one_ui_viewing_header_enabled")
        val PERFORMANCE_TURBO_ENABLED = booleanPreferencesKey("performance_turbo_enabled")
        val GLOBAL_ALL_APPS_HIFI_ENABLED = booleanPreferencesKey("global_all_apps_hifi_enabled")
        val GLOBAL_DSP_PRESET = stringPreferencesKey("global_dsp_preset")
        val GLOBAL_PREAMP_GAIN_DB = floatPreferencesKey("global_preamp_gain_db")
        val AUTO_REQUEST_USB_PERMISSION = booleanPreferencesKey("auto_request_usb_permission")
        val SYNC_SYSTEM_VOLUME_WITH_DAC = booleanPreferencesKey("sync_system_volume_with_dac")
        val PAUSE_ON_USB_DETACH = booleanPreferencesKey("pause_on_usb_detach")
        val DUCK_ON_AUDIO_FOCUS = booleanPreferencesKey("duck_on_audio_focus")
        val USB_HARDWARE_VOLUME_PERCENT = intPreferencesKey("usb_hardware_volume_percent")
        val USB_HARDWARE_MUTED = booleanPreferencesKey("usb_hardware_muted")
        val SAVED_FOLDER_TREES = stringPreferencesKey("saved_folder_tree_uris")
        val PLAYBACK_POSITIONS = stringPreferencesKey("playback_positions_json")
    }

    val savedFolderTreeUris: Flow<List<String>> = context.meldDataStore.data
        .map { prefs -> parseStringListJson(prefs[Keys.SAVED_FOLDER_TREES]) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    suspend fun addSavedFolderTreeUri(uriString: String) {
        val clean = uriString.trim()
        if (clean.isBlank()) return
        context.meldDataStore.edit { prefs ->
            val current = parseStringListJson(prefs[Keys.SAVED_FOLDER_TREES]).toMutableList()
            if (!current.contains(clean)) {
                current.add(clean)
                prefs[Keys.SAVED_FOLDER_TREES] = JSONArray(current).toString()
            }
        }
    }

    suspend fun removeSavedFolderTreeUri(uriString: String) {
        context.meldDataStore.edit { prefs ->
            val current = parseStringListJson(prefs[Keys.SAVED_FOLDER_TREES])
                .filterNot { it == uriString }
            prefs[Keys.SAVED_FOLDER_TREES] = JSONArray(current).toString()
        }
    }

    suspend fun getAllPlaybackPositionsSnapshot(): Map<String, Long> {
        val prefs = context.meldDataStore.data.first()
        val obj = parsePositionsJson(prefs[Keys.PLAYBACK_POSITIONS])
        val result = HashMap<String, Long>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optLong(k, 0L)
            if (v > 0L) result[k] = v
        }
        return result
    }

    suspend fun getSavedPlaybackPositionMs(uriString: String): Long {
        if (uriString.isBlank()) return 0L
        val prefs = context.meldDataStore.data.first()
        val obj = parsePositionsJson(prefs[Keys.PLAYBACK_POSITIONS])
        return obj.optLong(uriString, 0L).coerceAtLeast(0L)
    }

    suspend fun savePlaybackPositionMs(uriString: String, positionMs: Long, durationMs: Long) {
        if (uriString.isBlank()) return
        context.meldDataStore.edit { prefs ->
            val obj = parsePositionsJson(prefs[Keys.PLAYBACK_POSITIONS])
            val finishedOrNearStart = positionMs < 4_000L ||
                (durationMs > 0L && positionMs >= (durationMs - 4_000L).coerceAtLeast(0L))
            if (finishedOrNearStart || (durationMs in 1L..59_999L)) {
                obj.remove(uriString)
            } else {
                obj.put(uriString, positionMs)
                if (obj.length() > 100) {
                    val firstKey = obj.keys().asSequence().firstOrNull()
                    if (firstKey != null && firstKey != uriString) {
                        obj.remove(firstKey)
                    }
                }
            }
            prefs[Keys.PLAYBACK_POSITIONS] = obj.toString()
        }
    }

    private fun parseDacSettings(prefs: Preferences): DacSettings {
        val preferredId = prefs[Keys.PREFERRED_DEVICE_ID]?.takeIf { it > 0 }
        return DacSettings(
            exclusiveUsbMode = prefs[Keys.EXCLUSIVE_USB] ?: true,
            allAppsUsbBridgeEnabled = prefs[Keys.ALL_APPS_USB_BRIDGE] ?: true,
            backgroundServiceEnabled = prefs[Keys.BACKGROUND_SERVICE_ENABLED] ?: true,
            bitPerfectMode = prefs[Keys.BIT_PERFECT] ?: false,
            auxHighQualityMode = prefs[Keys.AUX_HQ_MODE] ?: true,
            bypassDspInBitPerfect = prefs[Keys.BYPASS_DSP] ?: true,
            targetSampleRate = TargetSampleRate.fromHz(prefs[Keys.TARGET_SAMPLE_RATE] ?: 0),
            targetBitDepth = TargetBitDepth.fromBits(prefs[Keys.TARGET_BIT_DEPTH] ?: 0),
            usbBufferPreset = UsbBufferPreset.fromMs(prefs[Keys.USB_BUFFER_MS] ?: 100),
            dsdOverPcmEnabled = prefs[Keys.DSD_DOP] ?: true,
            gaplessPlayback = prefs[Keys.GAPLESS] ?: true,
            preferredOutputDeviceId = preferredId,
            mediaVisualQuality = MediaVisualQuality.fromHeightPx(prefs[Keys.MEDIA_VISUAL_QUALITY] ?: 1080),
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            uiDesignStyle = UiDesignStyle.fromKey(prefs[Keys.UI_DESIGN_STYLE]),
            uiAccentColor = UiAccentColor.fromKey(prefs[Keys.UI_ACCENT_COLOR]),
            uiIconStyle = UiIconStyle.fromKey(prefs[Keys.UI_ICON_STYLE]),
            animationProfile = AnimationProfile.fromKey(prefs[Keys.ANIMATION_PROFILE]),
            dynamicPillEnabled = prefs[Keys.DYNAMIC_PILL_ENABLED] ?: true,
            liquidGlassEffectsEnabled = prefs[Keys.LIQUID_GLASS_EFFECTS_ENABLED] ?: true,
            oneUiViewingHeaderEnabled = prefs[Keys.ONE_UI_VIEWING_HEADER_ENABLED] ?: true,
            performanceTurboEnabled = prefs[Keys.PERFORMANCE_TURBO_ENABLED] ?: true,
            globalAllAppsHifiEnabled = prefs[Keys.GLOBAL_ALL_APPS_HIFI_ENABLED] ?: true,
            globalDspPreset = GlobalDspPreset.fromKey(prefs[Keys.GLOBAL_DSP_PRESET]),
            globalPreampGainDb = (prefs[Keys.GLOBAL_PREAMP_GAIN_DB] ?: 0.0f).coerceIn(-6.0f, 6.0f),
            autoRequestUsbPermission = prefs[Keys.AUTO_REQUEST_USB_PERMISSION] ?: true,
            syncSystemVolumeWithDac = prefs[Keys.SYNC_SYSTEM_VOLUME_WITH_DAC] ?: true,
            pauseOnUsbDetach = prefs[Keys.PAUSE_ON_USB_DETACH] ?: true,
            duckOnAudioFocus = prefs[Keys.DUCK_ON_AUDIO_FOCUS] ?: true,
            usbHardwareVolumePercent = (prefs[Keys.USB_HARDWARE_VOLUME_PERCENT] ?: 100).coerceIn(0, 100),
            usbHardwareMuted = prefs[Keys.USB_HARDWARE_MUTED] ?: false
        )
    }

    val dacSettings: Flow<DacSettings> = context.meldDataStore.data
        .map { prefs -> parseDacSettings(prefs) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    suspend fun updateDacSettings(transform: (DacSettings) -> DacSettings): DacSettings {
        var committed = DacSettings()
        context.meldDataStore.edit { prefs ->
            val current = parseDacSettings(prefs)
            val updated = transform(current)
            committed = updated
            if (updated == current) return@edit
            if (updated.exclusiveUsbMode != current.exclusiveUsbMode) {
                prefs[Keys.EXCLUSIVE_USB] = updated.exclusiveUsbMode
            }
            if (updated.allAppsUsbBridgeEnabled != current.allAppsUsbBridgeEnabled) {
                prefs[Keys.ALL_APPS_USB_BRIDGE] = updated.allAppsUsbBridgeEnabled
            }
            if (updated.backgroundServiceEnabled != current.backgroundServiceEnabled) {
                prefs[Keys.BACKGROUND_SERVICE_ENABLED] = updated.backgroundServiceEnabled
            }
            if (updated.bitPerfectMode != current.bitPerfectMode) {
                prefs[Keys.BIT_PERFECT] = updated.bitPerfectMode
            }
            if (updated.auxHighQualityMode != current.auxHighQualityMode) {
                prefs[Keys.AUX_HQ_MODE] = updated.auxHighQualityMode
            }
            if (updated.bypassDspInBitPerfect != current.bypassDspInBitPerfect) {
                prefs[Keys.BYPASS_DSP] = updated.bypassDspInBitPerfect
            }
            if (updated.targetSampleRate != current.targetSampleRate) {
                prefs[Keys.TARGET_SAMPLE_RATE] = updated.targetSampleRate.hz
            }
            if (updated.targetBitDepth != current.targetBitDepth) {
                prefs[Keys.TARGET_BIT_DEPTH] = updated.targetBitDepth.bits
            }
            if (updated.usbBufferPreset != current.usbBufferPreset) {
                prefs[Keys.USB_BUFFER_MS] = updated.usbBufferPreset.ms
            }
            if (updated.dsdOverPcmEnabled != current.dsdOverPcmEnabled) {
                prefs[Keys.DSD_DOP] = updated.dsdOverPcmEnabled
            }
            if (updated.gaplessPlayback != current.gaplessPlayback) {
                prefs[Keys.GAPLESS] = updated.gaplessPlayback
            }
            if (updated.preferredOutputDeviceId != current.preferredOutputDeviceId) {
                prefs[Keys.PREFERRED_DEVICE_ID] = updated.preferredOutputDeviceId ?: -1
            }
            if (updated.mediaVisualQuality != current.mediaVisualQuality) {
                prefs[Keys.MEDIA_VISUAL_QUALITY] = updated.mediaVisualQuality.heightPx
            }
            if (updated.darkTheme != current.darkTheme) {
                prefs[Keys.DARK_THEME] = updated.darkTheme
            }
            if (updated.dynamicColor != current.dynamicColor) {
                prefs[Keys.DYNAMIC_COLOR] = updated.dynamicColor
            }
            if (updated.uiDesignStyle != current.uiDesignStyle) {
                prefs[Keys.UI_DESIGN_STYLE] = updated.uiDesignStyle.key
            }
            if (updated.uiAccentColor != current.uiAccentColor) {
                prefs[Keys.UI_ACCENT_COLOR] = updated.uiAccentColor.key
            }
            if (updated.uiIconStyle != current.uiIconStyle) {
                prefs[Keys.UI_ICON_STYLE] = updated.uiIconStyle.key
            }
            if (updated.animationProfile != current.animationProfile) {
                prefs[Keys.ANIMATION_PROFILE] = updated.animationProfile.key
            }
            if (updated.dynamicPillEnabled != current.dynamicPillEnabled) {
                prefs[Keys.DYNAMIC_PILL_ENABLED] = updated.dynamicPillEnabled
            }
            if (updated.liquidGlassEffectsEnabled != current.liquidGlassEffectsEnabled) {
                prefs[Keys.LIQUID_GLASS_EFFECTS_ENABLED] = updated.liquidGlassEffectsEnabled
            }
            if (updated.oneUiViewingHeaderEnabled != current.oneUiViewingHeaderEnabled) {
                prefs[Keys.ONE_UI_VIEWING_HEADER_ENABLED] = updated.oneUiViewingHeaderEnabled
            }
            if (updated.performanceTurboEnabled != current.performanceTurboEnabled) {
                prefs[Keys.PERFORMANCE_TURBO_ENABLED] = updated.performanceTurboEnabled
            }
            if (updated.globalAllAppsHifiEnabled != current.globalAllAppsHifiEnabled) {
                prefs[Keys.GLOBAL_ALL_APPS_HIFI_ENABLED] = updated.globalAllAppsHifiEnabled
            }
            if (updated.globalDspPreset != current.globalDspPreset) {
                prefs[Keys.GLOBAL_DSP_PRESET] = updated.globalDspPreset.key
            }
            if (updated.globalPreampGainDb != current.globalPreampGainDb) {
                prefs[Keys.GLOBAL_PREAMP_GAIN_DB] = updated.globalPreampGainDb.coerceIn(-6.0f, 6.0f)
            }
            if (updated.autoRequestUsbPermission != current.autoRequestUsbPermission) {
                prefs[Keys.AUTO_REQUEST_USB_PERMISSION] = updated.autoRequestUsbPermission
            }
            if (updated.syncSystemVolumeWithDac != current.syncSystemVolumeWithDac) {
                prefs[Keys.SYNC_SYSTEM_VOLUME_WITH_DAC] = updated.syncSystemVolumeWithDac
            }
            if (updated.pauseOnUsbDetach != current.pauseOnUsbDetach) {
                prefs[Keys.PAUSE_ON_USB_DETACH] = updated.pauseOnUsbDetach
            }
            if (updated.duckOnAudioFocus != current.duckOnAudioFocus) {
                prefs[Keys.DUCK_ON_AUDIO_FOCUS] = updated.duckOnAudioFocus
            }
            if (updated.usbHardwareVolumePercent != current.usbHardwareVolumePercent) {
                prefs[Keys.USB_HARDWARE_VOLUME_PERCENT] = updated.usbHardwareVolumePercent.coerceIn(0, 100)
            }
            if (updated.usbHardwareMuted != current.usbHardwareMuted) {
                prefs[Keys.USB_HARDWARE_MUTED] = updated.usbHardwareMuted
            }
        }
        return committed
    }

    private fun parseStringListJson(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val value = arr.optString(i).trim()
                    if (value.isNotBlank()) add(value)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun parsePositionsJson(raw: String?): JSONObject {
        if (raw.isNullOrBlank()) return JSONObject()
        return runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }
}
