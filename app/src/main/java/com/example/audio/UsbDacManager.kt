package com.example.audio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import com.example.data.model.ActiveOutputRoute
import com.example.data.model.AudioOutputEndpoint
import com.example.data.model.HalSystemDiagnostics
import com.example.data.model.HeadphoneTransport
import com.example.data.model.OutputEndpointCategory
import com.example.data.model.UsbDacHardwareInfo
import com.example.data.model.UsbHardwareVolumeState
import com.example.data.model.UsbInterfaceDescriptorInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class UsbDacManager(private val context: Context) {

    companion object {
        const val ACTION_USB_PERMISSION = "com.example.meldaudio.USB_PERMISSION"
        const val MIN_AUDIOTRACK_PROBE_SAMPLE_RATE_HZ = 8000
        const val MAX_AUDIOTRACK_PROBE_SAMPLE_RATE_HZ = 192000

        data class UacCapabilityProbe(
            val sampleRates: List<Int>,
            val bitResolutions: List<Int>,
            val uac2ClockIds: List<Int> = emptyList(),
            val maxChannels: Int = 2,
            val uac2ClockAcInterfaceMap: Map<Int, Int> = emptyMap(),
            val usedAlsaFallback: Boolean = false,
            val uacFeatureUnitId: Int = 0,
            val uacFeatureAcInterfaceId: Int = 0,
            val hasHardwareVolumeControl: Boolean = false,
            val hasHardwareMuteControl: Boolean = false,
            val isUac2FeatureUnit: Boolean = false
        )

        data class AlsaPlaybackCapabilities(
            val sampleRates: List<Int>,
            val bitResolutions: List<Int>,
            val maxChannels: Int = 2
        )

        private data class StreamingAltCapabilities(
            val interfaceId: Int,
            val altSetting: Int,
            val rates: MutableSet<Int> = linkedSetOf(),
            val bits: MutableSet<Int> = linkedSetOf(),
            var maxChannels: Int = 2,
            var hasOutEndpoint: Boolean = false,
            var hasInEndpoint: Boolean = false
        )

        private val STANDARD_AUDIOPHILE_RATES = intArrayOf(
            44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000
        )

        fun isSafeAudioTrackProbeRate(sampleRateHz: Int): Boolean =
            sampleRateHz in MIN_AUDIOTRACK_PROBE_SAMPLE_RATE_HZ..MAX_AUDIOTRACK_PROBE_SAMPLE_RATE_HZ

        private fun read24Le(bytes: ByteArray, offset: Int): Int {
            return (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16)
        }

        private fun read32Le(bytes: ByteArray, offset: Int): Int {
            return (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 24)
        }

        fun mergeEndpointProductName(halName: String, usbProductName: String?): String {
            val cleanHal = halName.trim()
            val cleanUsb = usbProductName?.trim().orEmpty()
            if (cleanUsb.isBlank()) return cleanHal.ifBlank { "USB Audio DAC" }
            if (cleanHal.isBlank()) return cleanUsb
            val lowerHal = cleanHal.lowercase(Locale.US)
            val isGenericHal = lowerHal == "usb audio" ||
                lowerHal == "usb-c headset" ||
                lowerHal == "usb headset" ||
                lowerHal == "usb-c dac headset" ||
                lowerHal == "usb audio dac" ||
                lowerHal == "usb accessory" ||
                lowerHal.startsWith("usb-audio") ||
                lowerHal.startsWith("usb audio device")
            return when {
                isGenericHal -> cleanUsb
                cleanUsb.equals(cleanHal, ignoreCase = true) -> cleanUsb
                cleanHal.contains(cleanUsb, ignoreCase = true) -> cleanHal
                cleanUsb.contains(cleanHal, ignoreCase = true) -> cleanUsb
                else -> cleanHal
            }
        }

        fun parseAlsaStreamProcText(streamText: String): AlsaPlaybackCapabilities {
            val rates = linkedSetOf<Int>()
            val bits = linkedSetOf<Int>()
            var maxChannels = 2
            var inPlaybackSection = false

            for (rawLine in streamText.lineSequence()) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty()) continue
                when {
                    trimmed.startsWith("Playback:", ignoreCase = true) -> {
                        inPlaybackSection = true
                        continue
                    }
                    trimmed.startsWith("Capture:", ignoreCase = true) ||
                        trimmed.startsWith("Recording:", ignoreCase = true) -> {
                        inPlaybackSection = false
                        continue
                    }
                }
                if (!inPlaybackSection) continue

                if (trimmed.startsWith("Format:", ignoreCase = true)) {
                    val fmt = trimmed.substringAfter(':').trim().uppercase(Locale.US)
                    if (fmt.contains("S16")) bits.add(16)
                    if (fmt.contains("S24")) bits.add(24)
                    if (fmt.contains("S32")) bits.add(32)
                    if (fmt.contains("FLOAT")) bits.add(33)
                } else if (trimmed.startsWith("Channels:", ignoreCase = true)) {
                    val ch = trimmed.substringAfter(':').trim().toIntOrNull()
                    if (ch != null && ch in 1..16 && ch > maxChannels) maxChannels = ch
                } else if (trimmed.startsWith("Rates:", ignoreCase = true)) {
                    val rateSpec = trimmed.substringAfter(':').trim()
                    if (rateSpec.contains("continuous", ignoreCase = true)) {
                        val nums = Regex("""\d{4,6}""").findAll(rateSpec)
                            .mapNotNull { it.value.toIntOrNull() }
                            .filter { it in 8000..768000 }
                            .toList()
                        if (nums.size >= 2) {
                            val minR = nums.min()
                            val maxR = nums.max()
                            STANDARD_AUDIOPHILE_RATES.filter { it in minR..maxR }.forEach { rates.add(it) }
                        }
                    } else {
                        Regex("""\d{4,6}""").findAll(rateSpec)
                            .mapNotNull { it.value.toIntOrNull() }
                            .filter { it in 8000..768000 }
                            .forEach { rates.add(it) }
                    }
                }
            }

            return AlsaPlaybackCapabilities(
                sampleRates = rates.sorted(),
                bitResolutions = bits.sorted(),
                maxChannels = maxChannels
            )
        }

        fun parseRawUacDescriptorBytes(raw: ByteArray): UacCapabilityProbe {
            val clockSourceIds = linkedSetOf<Int>()
            val selectorInputClockIds = linkedSetOf<Int>()
            val fallbackClockSelectorIds = linkedSetOf<Int>()
            val clockAcIfMap = linkedMapOf<Int, Int>()

            // Track linear interface/endpoint context when standard USB 0x04/0x05 headers are present
            var sawInterfaceHeader = false
            var currentIfClass = -1
            var currentIfSubClass = -1
            var currentIfProtocol = 0
            var currentIfId = 0
            var currentAltSetting = 0
            val altGroups = linkedMapOf<Long, StreamingAltCapabilities>()
            val unclassifiedRates = linkedSetOf<Int>()
            val unclassifiedBits = linkedSetOf<Int>()
            var unclassifiedMaxCh = 2

            var featureUnitId = 0
            var featureAcInterfaceId = 0
            var hasFeatureVolume = false
            var hasFeatureMute = false
            var featureIsUac2 = false

            fun currentStreamingGroup(): StreamingAltCapabilities? {
                if (!sawInterfaceHeader || currentIfSubClass != 2) return null
                val key = ((currentIfId.toLong() and 0xFFL) shl 8) or (currentAltSetting.toLong() and 0xFFL)
                return altGroups.getOrPut(key) {
                    StreamingAltCapabilities(interfaceId = currentIfId, altSetting = currentAltSetting)
                }
            }

            var offset = 0
            while (offset + 1 < raw.size) {
                val len = raw[offset].toInt() and 0xFF
                if (len < 2 || offset + len > raw.size) break
                val descType = raw[offset + 1].toInt() and 0xFF

                if (descType == 0x04 && len >= 9) {
                    // Standard Interface Descriptor
                    sawInterfaceHeader = true
                    currentIfId = raw[offset + 2].toInt() and 0xFF
                    currentAltSetting = raw[offset + 3].toInt() and 0xFF
                    currentIfClass = raw[offset + 5].toInt() and 0xFF
                    currentIfSubClass = raw[offset + 6].toInt() and 0xFF
                    currentIfProtocol = raw[offset + 7].toInt() and 0xFF
                } else if (descType == 0x05 && len >= 7) {
                    // Standard Endpoint Descriptor
                    if (currentIfClass == UsbConstants.USB_CLASS_AUDIO && currentIfSubClass == 2) {
                        val epAddr = raw[offset + 2].toInt() and 0xFF
                        val group = currentStreamingGroup()
                        if ((epAddr and 0x80) == 0) {
                            group?.hasOutEndpoint = true
                        } else {
                            group?.hasInEndpoint = true
                        }
                    }
                } else if (descType == 0x24 && len >= 4) {
                    val subType = raw[offset + 2].toInt() and 0xFF
                    val inAudioControl = !sawInterfaceHeader ||
                        (currentIfClass == UsbConstants.USB_CLASS_AUDIO && currentIfSubClass == 1)
                    val inAudioStreaming = !sawInterfaceHeader ||
                        (currentIfClass == UsbConstants.USB_CLASS_AUDIO && currentIfSubClass == 2)

                    if (inAudioControl) {
                        // UAC 2.0 Clock Source (0x0A)
                        if (subType == 0x0A && len >= 7) {
                            val clockId = raw[offset + 3].toInt() and 0xFF
                            if (clockId > 0) {
                                clockSourceIds.add(clockId)
                                clockAcIfMap[clockId] = currentIfId
                            }
                        }
                        // UAC 2.0 Clock Selector (0x0B): resolve its input baCSourceID pins too
                        if (subType == 0x0B && len >= 7) {
                            val selectorId = raw[offset + 3].toInt() and 0xFF
                            val nrInPins = raw[offset + 4].toInt() and 0xFF
                            for (pin in 0 until nrInPins) {
                                val pinIdx = offset + 5 + pin
                                if (pinIdx < offset + len) {
                                    val srcClockId = raw[pinIdx].toInt() and 0xFF
                                    if (srcClockId > 0) {
                                        selectorInputClockIds.add(srcClockId)
                                        clockAcIfMap.putIfAbsent(srcClockId, currentIfId)
                                    }
                                }
                            }
                            if (selectorId > 0) {
                                fallbackClockSelectorIds.add(selectorId)
                                clockAcIfMap.putIfAbsent(selectorId, currentIfId)
                            }
                        }
                        // UAC 2.0 Clock Multiplier (0x0C): source clock ID at +4
                        if (subType == 0x0C && len >= 7) {
                            val multId = raw[offset + 3].toInt() and 0xFF
                            val srcId = raw[offset + 4].toInt() and 0xFF
                            if (srcId > 0) {
                                selectorInputClockIds.add(srcId)
                                clockAcIfMap.putIfAbsent(srcId, currentIfId)
                            }
                            if (multId > 0) {
                                selectorInputClockIds.add(multId)
                                clockAcIfMap.putIfAbsent(multId, currentIfId)
                            }
                        }
                        // UAC 1.0 & UAC 2.0 Feature Unit (0x06): Mute & Volume control discovery
                        if (subType == 0x06 && len >= 7) {
                            val unitId = raw[offset + 3].toInt() and 0xFF
                            var unitMute = false
                            var unitVol = false
                            val isUac2Unit = currentIfProtocol == 0x20
                            if (isUac2Unit && len >= 10) {
                                val ch0 = read32Le(raw, offset + 5)
                                val ch1 = if (len >= 14) read32Le(raw, offset + 9) else 0
                                val combined = ch0 or ch1
                                unitMute = (combined and 0x03) != 0
                                unitVol = (combined and 0x0C) != 0
                            } else if (!isUac2Unit && len >= 7) {
                                val bControlSize = raw[offset + 5].toInt() and 0xFF
                                if (bControlSize in 1..4 && offset + 6 < offset + len) {
                                    val ch0 = raw[offset + 6].toInt() and 0xFF
                                    val ch1 = if (offset + 6 + bControlSize < offset + len) {
                                        raw[offset + 6 + bControlSize].toInt() and 0xFF
                                    } else 0
                                    val combined = ch0 or ch1
                                    unitMute = (combined and 0x01) != 0
                                    unitVol = (combined and 0x02) != 0
                                }
                            }
                            if (unitId > 0 && ((unitVol || unitMute) || featureUnitId == 0)) {
                                if (!hasFeatureVolume || unitVol) {
                                    featureUnitId = unitId
                                    featureAcInterfaceId = currentIfId
                                    hasFeatureVolume = hasFeatureVolume || unitVol
                                    hasFeatureMute = hasFeatureMute || unitMute
                                    featureIsUac2 = isUac2Unit
                                }
                            }
                        }
                    }

                    if (inAudioStreaming) {
                        val group = currentStreamingGroup()
                        // AudioStreaming AS_GENERAL (0x01) for UAC 2.0 channel count (bNrChannels at +10)
                        if (subType == 0x01 && len >= 16) {
                            val ch = raw[offset + 10].toInt() and 0xFF
                            if (ch in 1..16) {
                                if (group != null) {
                                    if (ch > group.maxChannels) group.maxChannels = ch
                                } else if (ch > unclassifiedMaxCh) {
                                    unclassifiedMaxCh = ch
                                }
                            }
                        }
                        // AudioStreaming FORMAT_TYPE (0x02), FORMAT_TYPE_I (0x01)
                        if (subType == 0x02 && len >= 6) {
                            val formatType = raw[offset + 3].toInt() and 0xFF
                            if (formatType == 0x01) {
                                if (len >= 11) {
                                    // UAC 1.0 FORMAT_TYPE_I
                                    val ch = raw[offset + 4].toInt() and 0xFF
                                    if (ch in 1..16) {
                                        if (group != null) {
                                            if (ch > group.maxChannels) group.maxChannels = ch
                                        } else if (ch > unclassifiedMaxCh) {
                                            unclassifiedMaxCh = ch
                                        }
                                    }
                                    val subFrameSize = raw[offset + 5].toInt() and 0xFF
                                    val rawBitRes = raw[offset + 6].toInt() and 0xFF
                                    val inferredBits = when {
                                        rawBitRes in listOf(16, 24, 32) -> rawBitRes
                                        subFrameSize in 2..4 -> subFrameSize * 8
                                        else -> 0
                                    }
                                    if (inferredBits > 0) {
                                        if (group != null) group.bits.add(inferredBits) else unclassifiedBits.add(inferredBits)
                                    }
                                    val samFreqType = raw[offset + 7].toInt() and 0xFF
                                    if (samFreqType == 0 && len >= 14) {
                                        val minRate = read24Le(raw, offset + 8)
                                        val maxRate = read24Le(raw, offset + 11)
                                        if (minRate in 8000..768000 && maxRate in minRate..768000) {
                                            val matched = STANDARD_AUDIOPHILE_RATES.filter { it in minRate..maxRate }
                                            if (matched.isNotEmpty()) {
                                                matched.forEach { r ->
                                                    if (group != null) group.rates.add(r) else unclassifiedRates.add(r)
                                                }
                                            } else {
                                                if (group != null) {
                                                    group.rates.add(minRate)
                                                    group.rates.add(maxRate)
                                                } else {
                                                    unclassifiedRates.add(minRate)
                                                    unclassifiedRates.add(maxRate)
                                                }
                                            }
                                        }
                                    } else {
                                        var pos = offset + 8
                                        repeat(samFreqType) {
                                            if (pos + 2 < offset + len) {
                                                val r = read24Le(raw, pos)
                                                if (r in 8000..768000) {
                                                    if (group != null) group.rates.add(r) else unclassifiedRates.add(r)
                                                }
                                            }
                                            pos += 3
                                        }
                                    }
                                } else if (len == 6) {
                                    // UAC 2.0 Type I format descriptor: bSubslotSize at +4, bBitResolution at +5
                                    val subslotSize = raw[offset + 4].toInt() and 0xFF
                                    val rawBitRes = raw[offset + 5].toInt() and 0xFF
                                    val inferredBits = when {
                                        rawBitRes in listOf(16, 24, 32) -> rawBitRes
                                        subslotSize in 2..4 -> subslotSize * 8
                                        else -> 0
                                    }
                                    if (inferredBits > 0) {
                                        if (group != null) group.bits.add(inferredBits) else unclassifiedBits.add(inferredBits)
                                    }
                                }
                            }
                        }
                    }
                }
                offset += len
            }

            val rates = linkedSetOf<Int>().apply { addAll(unclassifiedRates) }
            val bits = linkedSetOf<Int>().apply { addAll(unclassifiedBits) }
            var maxChannels = unclassifiedMaxCh

            if (altGroups.isNotEmpty()) {
                val outGroups = altGroups.values.filter { it.hasOutEndpoint }
                // Exclude mic/recording-only alt settings when playback OUT groups are present
                val selectedGroups = outGroups.ifEmpty {
                    altGroups.values.filter { !it.hasInEndpoint }.ifEmpty { altGroups.values.toList() }
                }
                for (grp in selectedGroups) {
                    rates.addAll(grp.rates)
                    bits.addAll(grp.bits)
                    if (grp.maxChannels > maxChannels) maxChannels = grp.maxChannels
                }
            }

            val orderedClocks = linkedSetOf<Int>().apply {
                addAll(clockSourceIds)
                addAll(selectorInputClockIds)
                if (isEmpty()) addAll(fallbackClockSelectorIds)
            }

            return UacCapabilityProbe(
                sampleRates = rates.sorted(),
                bitResolutions = bits.sorted(),
                uac2ClockIds = orderedClocks.toList(),
                maxChannels = maxChannels,
                uac2ClockAcInterfaceMap = clockAcIfMap,
                uacFeatureUnitId = featureUnitId,
                uacFeatureAcInterfaceId = featureAcInterfaceId,
                hasHardwareVolumeControl = hasFeatureVolume,
                hasHardwareMuteControl = hasFeatureMute,
                isUac2FeatureUnit = featureIsUac2
            )
        }

        private val SPEAKER_PRODUCT_KEYWORDS = listOf(
            "speaker", "speakers", "soundbar", "subwoofer", "woofer", "boombox",
            "car", "carplay", "android auto", "uconnect", "car audio", "automotive",
            "vehicle", "toyota", "honda", "ford", "mazda", "hyundai", "kia",
            "nissan", "subaru", "bmw", "mercedes", "audi", "tesla", "pioneer",
            "kenwood", "alpine", "clarion", "sonos", "homepod", "echo dot",
            "echo studio", "nest audio", "nest mini", "google home", "soundlink",
            "jbl flip", "jbl charge", "jbl pulse", "jbl xtreme", "jbl boom",
            "jbl go", "jbl clip", "jbl party", "marshall acton", "stanmore",
            "woburn", "kilburn", "tufton", "ue boom", "megaboom", "wonderboom",
            "tribit", "onyx studio", "aura studio", "harman kardon",
            "television", "android tv", "hdmi", "studio monitor", "desktop monitor",
            "pc monitor", "tv monitor", "gaming monitor", "hdmi monitor", "lcd monitor",
            "led monitor", "reference monitor", "projector",
            "receiver", "avr", "sound system"
        )

        private val CAR_TOKEN_REGEX = Regex("""\b(car|auto|tv|avr|bt\s*spk|spk)\b""", RegexOption.IGNORE_CASE)

        fun isSpeakerOrCarOrNonHeadphoneName(name: String): Boolean {
            val lower = name.trim().lowercase(Locale.US)
            if (lower.isBlank()) return false
            return SPEAKER_PRODUCT_KEYWORDS.any { lower.contains(it) } ||
                CAR_TOKEN_REGEX.containsMatchIn(lower)
        }

        fun classifyEndpoint(
            typeCode: Int,
            productName: String,
            deviceId: Int? = null
        ): ActiveOutputRoute {
            val cleanName = productName.trim().ifBlank { "Audio Output" }
            val looksLikeSpeakerOrCar = isSpeakerOrCarOrNonHeadphoneName(cleanName)

            val isNonHeadphoneType = when {
                typeCode == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> true
                typeCode == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> true
                typeCode == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> true
                typeCode == AudioDeviceInfo.TYPE_HDMI -> true
                typeCode == AudioDeviceInfo.TYPE_HDMI_ARC -> true
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && typeCode == AudioDeviceInfo.TYPE_HDMI_EARC -> true
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && typeCode == AudioDeviceInfo.TYPE_BLE_SPEAKER -> true
                typeCode == AudioDeviceInfo.TYPE_TELEPHONY -> true
                typeCode == AudioDeviceInfo.TYPE_DOCK -> true
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && typeCode == AudioDeviceInfo.TYPE_DOCK_ANALOG -> true
                typeCode == AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> true
                typeCode == AudioDeviceInfo.TYPE_LINE_ANALOG -> true
                typeCode == AudioDeviceInfo.TYPE_LINE_DIGITAL -> true
                typeCode == AudioDeviceInfo.TYPE_AUX_LINE -> true
                typeCode == AudioDeviceInfo.TYPE_UNKNOWN -> true
                else -> false
            }

            if (isNonHeadphoneType || looksLikeSpeakerOrCar) {
                val reasonLabel = when {
                    typeCode == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                        typeCode == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "Internal Device Speaker"
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && typeCode == AudioDeviceInfo.TYPE_BLE_SPEAKER ->
                        "Bluetooth Speaker"
                    typeCode == AudioDeviceInfo.TYPE_HDMI ||
                        typeCode == AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI Display / Soundbar"
                    typeCode == AudioDeviceInfo.TYPE_AUX_LINE ||
                        typeCode == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                        typeCode == AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Car / External Line-Out ($cleanName)"
                    else -> "Speaker / Car Audio ($cleanName)"
                }
                return ActiveOutputRoute(
                    isHeadphone = false,
                    transport = HeadphoneTransport.NONE_OR_SPEAKER,
                    detectedDeviceName = cleanName,
                    typeLabel = reasonLabel,
                    deviceId = deviceId,
                    blockReason = "$reasonLabel active — Headphone USB / Aux output standby"
                )
            }

            val isUsb = typeCode == AudioDeviceInfo.TYPE_USB_DEVICE ||
                typeCode == AudioDeviceInfo.TYPE_USB_ACCESSORY ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && typeCode == AudioDeviceInfo.TYPE_USB_HEADSET)

            val isWired = typeCode == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                typeCode == AudioDeviceInfo.TYPE_WIRED_HEADSET

            val isBluetoothHeadset = typeCode == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && typeCode == AudioDeviceInfo.TYPE_BLE_HEADSET) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && typeCode == AudioDeviceInfo.TYPE_HEARING_AID)

            return when {
                isUsb -> ActiveOutputRoute(
                    isHeadphone = true,
                    transport = HeadphoneTransport.USB_HEADSET_DAC,
                    detectedDeviceName = cleanName,
                    typeLabel = "USB-C DAC / Headset",
                    deviceId = deviceId,
                    blockReason = ""
                )
                isWired -> ActiveOutputRoute(
                    isHeadphone = true,
                    transport = HeadphoneTransport.WIRED_35MM,
                    detectedDeviceName = cleanName,
                    typeLabel = "3.5mm Wired Headphones",
                    deviceId = deviceId,
                    blockReason = ""
                )
                isBluetoothHeadset -> ActiveOutputRoute(
                    isHeadphone = true,
                    transport = HeadphoneTransport.BLUETOOTH_HEADSET,
                    detectedDeviceName = cleanName,
                    typeLabel = "Bluetooth Headphones",
                    deviceId = deviceId,
                    blockReason = ""
                )
                else -> ActiveOutputRoute(
                    isHeadphone = false,
                    transport = HeadphoneTransport.NONE_OR_SPEAKER,
                    detectedDeviceName = cleanName,
                    typeLabel = "Non-Headphone Output",
                    deviceId = deviceId,
                    blockReason = "Non-headphone output ($cleanName) active"
                )
            }
        }

        fun classifyAnythingOutputCategory(typeCode: Int, productName: String): String {
            val lower = productName.trim().lowercase(Locale.US)
            return when {
                lower.contains("soundbar") || lower.contains("sonos beam") || lower.contains("arc") || lower.contains("bar") && typeCode == AudioDeviceInfo.TYPE_HDMI_ARC ->
                    "Soundbar"
                lower.contains("tv") || lower.contains("television") || lower.contains("bravia") || lower.contains("oled") ||
                    typeCode == AudioDeviceInfo.TYPE_HDMI || typeCode == AudioDeviceInfo.TYPE_HDMI_ARC ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && typeCode == AudioDeviceInfo.TYPE_HDMI_EARC) ->
                    "TV / HDMI Display Speaker"
                lower.contains("car") || lower.contains("carplay") || lower.contains("android auto") ||
                    lower.contains("vehicle") || CAR_TOKEN_REGEX.containsMatchIn(lower) ->
                    "Car Cabin Audio System"
                lower.contains("buds") || lower.contains("airpods") || lower.contains("iem") || lower.contains("earphone") ->
                    "Earbuds / In-Ear Monitors"
                typeCode == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || typeCode == AudioDeviceInfo.TYPE_WIRED_HEADSET ->
                    "Wired Headphones"
                typeCode == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && typeCode == AudioDeviceInfo.TYPE_BLE_HEADSET) ->
                    if (isSpeakerOrCarOrNonHeadphoneName(productName)) "Portable Bluetooth Speaker" else "Bluetooth Headphones / Earbuds"
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && typeCode == AudioDeviceInfo.TYPE_BLE_SPEAKER ->
                    "Portable Bluetooth Speaker"
                typeCode == AudioDeviceInfo.TYPE_USB_DEVICE || typeCode == AudioDeviceInfo.TYPE_USB_ACCESSORY ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && typeCode == AudioDeviceInfo.TYPE_USB_HEADSET) ->
                    "USB Audio DAC / Transducer"
                typeCode == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || typeCode == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE ->
                    "Phone / Tablet Built-in Speaker"
                typeCode == AudioDeviceInfo.TYPE_AUX_LINE || typeCode == AudioDeviceInfo.TYPE_LINE_ANALOG || typeCode == AudioDeviceInfo.TYPE_LINE_DIGITAL ->
                    "External Speaker / Studio Monitor / Line-Out"
                else -> "External Audio System"
            }
        }
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    data class UsbDetectionServiceStatus(
        val isServiceActive: Boolean = false,
        val isForegroundActive: Boolean = false,
        val statusSummary: String = "USB Audio Detection Service initializing..."
    )

    private val _outputEndpoints = MutableStateFlow<List<AudioOutputEndpoint>>(emptyList())
    val outputEndpoints: StateFlow<List<AudioOutputEndpoint>> = _outputEndpoints.asStateFlow()

    private val _usbHardwareDevices = MutableStateFlow<List<UsbDacHardwareInfo>>(emptyList())
    val usbHardwareDevices: StateFlow<List<UsbDacHardwareInfo>> = _usbHardwareDevices.asStateFlow()

    private val _activeBitPerfectStatus = MutableStateFlow("Standby")
    val activeBitPerfectStatus: StateFlow<String> = _activeBitPerfectStatus.asStateFlow()

    private val _lastEventLog = MutableStateFlow("Audio HAL & USB Host monitor ready")
    val lastEventLog: StateFlow<String> = _lastEventLog.asStateFlow()

    private val _detectionServiceStatus = MutableStateFlow(UsbDetectionServiceStatus())
    val detectionServiceStatus: StateFlow<UsbDetectionServiceStatus> = _detectionServiceStatus.asStateFlow()

    private val _activeOutputRoute = MutableStateFlow(ActiveOutputRoute())
    val activeOutputRoute: StateFlow<ActiveOutputRoute> = _activeOutputRoute.asStateFlow()

    private val _routeEpoch = MutableStateFlow(0L)
    val routeEpoch: StateFlow<Long> = _routeEpoch.asStateFlow()

    private val _usbHardwareVolume = MutableStateFlow(UsbHardwareVolumeState())
    val usbHardwareVolume: StateFlow<UsbHardwareVolumeState> = _usbHardwareVolume.asStateFlow()

    private val _halDiagnostics = MutableStateFlow(HalSystemDiagnostics())
    val halDiagnostics: StateFlow<HalSystemDiagnostics> = _halDiagnostics.asStateFlow()

    var onUsbDeviceAttachedCallback: ((UsbDevice?) -> Unit)? = null
    var onUsbDeviceDetachedCallback: ((UsbDevice) -> Unit)? = null
    var onUsbPermissionResultCallback: ((UsbDevice, Boolean) -> Unit)? = null
    var onManualScanRequestedCallback: (() -> Unit)? = null

    @Volatile
    private var selectedDeviceId: Int? = null
    private val syncLock = Any()
    private val usbClaimLock = Any()
    private val claimedExclusiveInterfaces = ConcurrentHashMap<String, Int>()
    private val probedRatesCache = ConcurrentHashMap<Int, List<Int>>()
    private var activeBitPerfectDevice: AudioDeviceInfo? = null
    private var activeBitPerfectRateHz: Int = 0
    private var activeBitPerfectEncoding: Int = 0
    private var mixerListenerExecutor: ExecutorService? = null
    private var registeredMixerListener: Any? = null
    private val mediaAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            val addedUsb = addedDevices?.any { isUsbAudioDevice(it) } == true
            if (addedUsb) {
                refreshAll()
                onManualScanRequestedCallback?.invoke()
            } else {
                refreshEndpointsAsync()
            }
            addedDevices?.firstOrNull {
                isUsbAudioDevice(it) || isAuxWiredDevice(it) || isBluetoothHeadphoneDevice(it)
            }?.let { dev ->
                _lastEventLog.value = "Detected output: ${dev.productName} (${deviceTypeLabel(dev.type)})"
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            val removedUsb = removedDevices?.any { isUsbAudioDevice(it) } == true
            removedDevices?.forEach { removed ->
                probedRatesCache.remove(removed.id)
                if (removed.id == selectedDeviceId) {
                    selectedDeviceId = null
                }
                if (activeBitPerfectDevice?.id == removed.id) {
                    clearBitPerfectMixer()
                }
            }
            if (removedUsb) {
                refreshAll()
            } else {
                refreshEndpointsAsync()
            }
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = getParcelableUsbDevice(intent)
                    val extraGranted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val verifiedGranted = device != null && extraGranted && (usbManager?.hasPermission(device) == true)
                    if (device != null) {
                        _lastEventLog.value = if (verifiedGranted) {
                            "USB Host permission granted for ${device.productName ?: device.deviceName}"
                        } else {
                            "USB Host permission denied for ${device.productName ?: device.deviceName}"
                        }
                        refreshAll()
                        onUsbPermissionResultCallback?.invoke(device, verifiedGranted)
                    } else {
                        refreshAll()
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = getParcelableUsbDevice(intent)
                    _lastEventLog.value = "USB attached: ${device?.productName ?: "USB Audio Device"}"
                    refreshAll()
                    onUsbDeviceAttachedCallback?.invoke(device)
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = getParcelableUsbDevice(intent)
                    if (device != null) {
                        releaseExclusiveUsbAccess(device.deviceName)
                        _lastEventLog.value = "USB detached: ${device.productName ?: device.deviceName}"
                        onUsbDeviceDetachedCallback?.invoke(device)
                    }
                    refreshAll()
                }
            }
        }
    }

    private var receiversRegistered = false

    fun startMonitoring() {
        if (!receiversRegistered) {
            try {
                audioManager?.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
            } catch (_: Throwable) {
            }
            try {
                val filter = IntentFilter().apply {
                    addAction(ACTION_USB_PERMISSION)
                    addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                    addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(usbReceiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    context.registerReceiver(usbReceiver, filter)
                }
                receiversRegistered = true
            } catch (_: Throwable) {
            }
            registerBitPerfectMixerListener()
        }
        refreshAll()
    }

    fun stopMonitoring() {
        if (receiversRegistered) {
            try {
                audioManager?.unregisterAudioDeviceCallback(deviceCallback)
            } catch (_: Throwable) {
            }
            try {
                context.unregisterReceiver(usbReceiver)
            } catch (_: Throwable) {
            }
            unregisterBitPerfectMixerListener()
            receiversRegistered = false
        }
        releaseAllExclusiveConnections()
        clearBitPerfectMixer()
    }

    fun handleUsbAttachedIntent(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        val device = getParcelableUsbDevice(intent)
        if (device != null) {
            _lastEventLog.value = "USB attached via Host intent: ${device.productName ?: device.deviceName}"
            refreshAll()
            onUsbDeviceAttachedCallback?.invoke(device)
        } else {
            scanAndRequestUsbPermissions()
        }
    }

    private fun registerBitPerfectMixerListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (registeredMixerListener != null) return
        val manager = audioManager ?: return
        try {
            val executor = Executors.newSingleThreadExecutor()
            val listener = AudioManager.OnPreferredMixerAttributesChangedListener { attributes, device, mixerAttributes ->
                if (attributes.usage == AudioAttributes.USAGE_MEDIA && isUsbAudioDevice(device)) {
                    if (mixerAttributes != null &&
                        mixerAttributes.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                    ) {
                        activeBitPerfectDevice = device
                        activeBitPerfectRateHz = mixerAttributes.format.sampleRate
                        activeBitPerfectEncoding = mixerAttributes.format.encoding
                        val khz = mixerAttributes.format.sampleRate / 1000.0
                        val rateTxt = if (khz % 1.0 == 0.0) {
                            "${khz.toInt()} kHz"
                        } else {
                            String.format(Locale.US, "%.1f kHz", khz)
                        }
                        val encTxt = encodingLabel(mixerAttributes.format.encoding) ?: "PCM"
                        _activeBitPerfectStatus.value = "BIT-PERFECT • $rateTxt • $encTxt"
                        _lastEventLog.value = "HAL locked Bit-Perfect USB stream: $rateTxt / $encTxt"
                    } else if (activeBitPerfectDevice?.id == device.id) {
                        activeBitPerfectDevice = null
                        activeBitPerfectRateHz = 0
                        activeBitPerfectEncoding = 0
                        _activeBitPerfectStatus.value = "Standard Mixer"
                    }
                }
            }
            manager.addOnPreferredMixerAttributesChangedListener(executor, listener)
            mixerListenerExecutor = executor
            registeredMixerListener = listener
        } catch (_: Throwable) {
        }
    }

    private fun unregisterBitPerfectMixerListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val listener = registeredMixerListener as? AudioManager.OnPreferredMixerAttributesChangedListener
        if (listener != null) {
            try {
                audioManager?.removeOnPreferredMixerAttributesChangedListener(listener)
            } catch (_: Throwable) {
            }
        }
        registeredMixerListener = null
        try {
            mixerListenerExecutor?.shutdownNow()
        } catch (_: Throwable) {
        }
        mixerListenerExecutor = null
    }

    fun refreshAll() {
        scope.launch {
            refreshUsbHardwareDevicesSync()
            refreshEndpointsSync()
            refreshHalAndVolumeDiagnosticsSync()
        }
    }

    fun refreshAllSync() {
        refreshUsbHardwareDevicesSync()
        refreshEndpointsSync()
        refreshHalAndVolumeDiagnosticsSync()
    }

    fun scanAndRequestUsbPermissions() {
        refreshAll()
        onManualScanRequestedCallback?.invoke()
    }

    fun updateDetectionServiceStatus(
        active: Boolean,
        summary: String,
        foregroundActive: Boolean = _detectionServiceStatus.value.isForegroundActive
    ) {
        _detectionServiceStatus.value = UsbDetectionServiceStatus(
            isServiceActive = active,
            isForegroundActive = foregroundActive,
            statusSummary = summary
        )
    }

    fun appendEventLog(message: String) {
        _lastEventLog.value = message
    }

    fun selectUsbEndpointMatching(device: UsbDevice): AudioDeviceInfo? {
        val manager = audioManager ?: return null
        return try {
            val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val usbOutputs = outputs.filter { isUsbAudioDevice(it) }
            val prodName = device.productName?.trim().orEmpty()
            val matched = usbOutputs.firstOrNull { info ->
                prodName.isNotBlank() && info.productName?.toString()?.contains(prodName, ignoreCase = true) == true
            } ?: usbOutputs.firstOrNull()
            if (matched != null) {
                selectPreferredDevice(matched.id)
            }
            matched
        } catch (_: Throwable) {
            null
        }
    }

    fun syncPreferredDevice(preferredId: Int?) {
        val currentIds = _outputEndpoints.value.map { it.deviceId }.toSet()
        val resolvedId = if (preferredId != null && (currentIds.isEmpty() || currentIds.contains(preferredId))) {
            preferredId
        } else {
            null
        }
        if (selectedDeviceId != resolvedId) {
            selectedDeviceId = resolvedId
            refreshEndpointsAsync()
        }
    }

    fun selectPreferredDevice(deviceId: Int?) {
        if (selectedDeviceId != deviceId) {
            selectedDeviceId = deviceId
            _routeEpoch.update { it + 1L }
            refreshEndpointsAsync()
        }
    }

    fun getSelectedAudioDeviceInfo(): AudioDeviceInfo? {
        val manager = audioManager ?: return null
        return try {
            val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val explicit = selectedDeviceId?.let { id -> outputs.firstOrNull { it.id == id } }
            explicit
                ?: outputs.firstOrNull { isUsbAudioDevice(it) }
                ?: outputs.firstOrNull { isAuxWiredDevice(it) }
        } catch (_: Throwable) {
            null
        }
    }

    fun isExplicitlyRoutedToExternalHardware(): Boolean {
        val id = selectedDeviceId
        if (id != null) {
            return audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { it.id == id } == true
        }
        val dev = getSelectedAudioDeviceInfo() ?: return false
        return isUsbAudioDevice(dev)
    }

    private fun refreshEndpointsAsync() {
        scope.launch {
            refreshEndpointsSync()
        }
    }

    private fun refreshEndpointsSync() {
        synchronized(syncLock) {
            val manager = audioManager ?: return
            try {
                val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                if (selectedDeviceId != null && outputs.none { it.id == selectedDeviceId }) {
                    selectedDeviceId = null
                }
                val activeSelected = selectedDeviceId
                    ?: outputs.firstOrNull { isUsbAudioDevice(it) }?.id
                    ?: outputs.firstOrNull { isAuxWiredDevice(it) }?.id
                    ?: outputs.firstOrNull()?.id

                val usbHardwareSnapshot = _usbHardwareDevices.value
                val mapped = outputs.map { info ->
                    val (profileRates, profileEncodings, profileMaxChannels) = extractAudioProfileCapabilities(info)
                    val bitPerfectCap = queryBitPerfectCapabilities(info)
                    val bitPerfectRates = bitPerfectCap.bitPerfectRates
                    val matchingUsbHw = matchUsbHardwareForAudioDevice(info, usbHardwareSnapshot)
                    val uacRates = matchingUsbHw?.uacDetectedSampleRates.orEmpty()
                    val uacEncodings = matchingUsbHw?.uacBitResolutions.orEmpty().map { bits ->
                        if (bits == 33) "32-bit Float" else "${bits}-bit PCM"
                    }

                    val reportedRates = (
                        info.sampleRates.filter { it > 0 } +
                            profileRates +
                            bitPerfectRates
                        ).distinct().sorted()
                    val baseRates = if (reportedRates.isNotEmpty()) {
                        reportedRates
                    } else {
                        probeSupportedSampleRates(info, bitPerfectRates)
                    }
                    val rates = (baseRates + uacRates).distinct().sorted()

                    val encodings = (
                        info.encodings.toList().mapNotNull { encodingLabel(it) } +
                            profileEncodings.mapNotNull { encodingLabel(it) } +
                            bitPerfectCap.encodings.mapNotNull { encodingLabel(it) } +
                            uacEncodings
                        )
                        .distinct()
                        .sortedBy { encodingSortOrder(it) }
                        .ifEmpty { listOf("16-bit PCM") }

                    val maxChannels = maxOf(
                        info.channelCounts.maxOrNull() ?: 2,
                        profileMaxChannels,
                        bitPerfectCap.maxChannels
                    )

                    val detectionSource = when {
                        bitPerfectRates.isNotEmpty() && uacRates.isNotEmpty() ->
                            "Bit-Perfect Mixer + USB UAC Descriptor"
                        uacRates.isNotEmpty() && profileRates.isNotEmpty() ->
                            "USB UAC Descriptor + Android AudioProfile"
                        uacRates.isNotEmpty() ->
                            "USB UAC Hardware Descriptor + AudioDeviceInfo"
                        bitPerfectRates.isNotEmpty() ->
                            "Bit-Perfect Mixer + AudioDeviceInfo HAL"
                        profileRates.isNotEmpty() ->
                            "AudioProfile Hardware Descriptor"
                        reportedRates.isNotEmpty() ->
                            "AudioDeviceInfo Hardware Descriptor"
                        else ->
                            "System Mixer Rate Fallback"
                    }

                    val rawProduct = info.productName?.toString()?.takeIf { it.isNotBlank() }
                        ?: deviceTypeLabel(info.type)
                    val displayName = if (matchingUsbHw != null) {
                        mergeEndpointProductName(rawProduct, matchingUsbHw.productName)
                    } else {
                        rawProduct
                    }

                    AudioOutputEndpoint(
                        deviceId = info.id,
                        productName = displayName,
                        category = categorizeDevice(info.type),
                        typeCode = info.type,
                        typeLabel = deviceTypeLabel(info.type),
                        supportedSampleRates = rates,
                        maxSupportedSampleRateHz = rates.maxOrNull() ?: 48000,
                        supportedEncodings = encodings,
                        maxChannels = maxChannels,
                        supportsBitPerfectMixer = bitPerfectRates.isNotEmpty(),
                        bitPerfectMixerRates = bitPerfectRates,
                        detectionSource = detectionSource,
                        isSelected = info.id == activeSelected
                    )
                }.sortedWith(
                    compareBy<AudioOutputEndpoint> {
                        when (it.category) {
                            OutputEndpointCategory.USB_DAC -> 0
                            OutputEndpointCategory.AUX_WIRED -> 1
                            OutputEndpointCategory.BLUETOOTH -> 2
                            OutputEndpointCategory.SPEAKER -> 3
                            OutputEndpointCategory.OTHER -> 4
                        }
                    }.thenBy { it.productName }
                )
                _outputEndpoints.value = mapped

                val routedInfo = resolveActiveAudioDeviceInfo(manager, outputs)
                _activeOutputRoute.value = if (routedInfo != null) {
                    val matchedUsb = matchUsbHardwareForAudioDevice(routedInfo, usbHardwareSnapshot)
                    val rawProduct = routedInfo.productName?.toString()?.takeIf { it.isNotBlank() }
                        ?: deviceTypeLabel(routedInfo.type)
                    val displayProduct = if (matchedUsb != null) {
                        mergeEndpointProductName(rawProduct, matchedUsb.productName)
                    } else {
                        rawProduct
                    }
                    classifyEndpoint(
                        typeCode = routedInfo.type,
                        productName = displayProduct,
                        deviceId = routedInfo.id
                    )
                } else {
                    ActiveOutputRoute()
                }
                _routeEpoch.update { it + 1L }
            } catch (_: Throwable) {
            }
        }
    }

    private fun resolveActiveAudioDeviceInfo(
        manager: AudioManager,
        outputs: Array<AudioDeviceInfo>
    ): AudioDeviceInfo? {
        selectedDeviceId?.let { id ->
            outputs.firstOrNull { it.id == id }?.let { return it }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val systemRouted = runCatching {
                manager.getAudioDevicesForAttributes(mediaAttributes).firstOrNull()
            }.getOrNull()
            if (systemRouted != null) {
                return systemRouted
            }
        }
        return outputs.firstOrNull { isUsbAudioDevice(it) }
            ?: outputs.firstOrNull { isAuxWiredDevice(it) }
            ?: outputs.firstOrNull { isBluetoothHeadphoneDevice(it) }
            ?: outputs.firstOrNull()
    }

    private fun isBluetoothHeadphoneDevice(info: AudioDeviceInfo): Boolean {
        return info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.type == AudioDeviceInfo.TYPE_BLE_HEADSET) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.type == AudioDeviceInfo.TYPE_HEARING_AID)
    }

    private fun refreshUsbHardwareDevicesAsync() {
        scope.launch {
            refreshUsbHardwareDevicesSync()
        }
    }

    private fun collectDeviceInterfaces(dev: UsbDevice): List<UsbInterface> {
        if (dev.interfaceCount > 0) {
            return (0 until dev.interfaceCount).map { dev.getInterface(it) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && dev.configurationCount > 0) {
            val out = mutableListOf<UsbInterface>()
            for (c in 0 until dev.configurationCount) {
                val cfg = dev.getConfiguration(c)
                for (i in 0 until cfg.interfaceCount) {
                    out.add(cfg.getInterface(i))
                }
            }
            return out
        }
        return emptyList()
    }

    private fun hasUsbAudioInterface(dev: UsbDevice): Boolean {
        if (dev.deviceClass == UsbConstants.USB_CLASS_AUDIO) return true
        return collectDeviceInterfaces(dev).any { it.interfaceClass == UsbConstants.USB_CLASS_AUDIO }
    }

    private fun refreshUsbHardwareDevicesSync() {
        synchronized(usbClaimLock) {
            val manager = usbManager ?: run {
                _usbHardwareDevices.value = emptyList()
                return
            }
            try {
                val list = manager.deviceList.values
                    .filter { hasUsbAudioInterface(it) }
                    .map { dev ->
                        val rawInterfaces = collectDeviceInterfaces(dev)
                        val interfaces = rawInterfaces.map { intf ->
                            var hasIsocOut = false
                            var maxPkt = 0
                            for (e in 0 until intf.endpointCount) {
                                val ep = intf.getEndpoint(e)
                                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_ISOC &&
                                    ep.direction == UsbConstants.USB_DIR_OUT
                                ) {
                                    hasIsocOut = true
                                }
                                if (ep.maxPacketSize > maxPkt) maxPkt = ep.maxPacketSize
                            }
                            val clsLabel = when {
                                intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.interfaceSubclass == 1 ->
                                    "Audio Control"
                                intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.interfaceSubclass == 2 ->
                                    "Audio Streaming"
                                intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.interfaceSubclass == 3 ->
                                    "MIDI Streaming"
                                intf.interfaceClass == UsbConstants.USB_CLASS_HID ->
                                    "HID Volume/Controls"
                                else -> "Class ${intf.interfaceClass}"
                            }
                            UsbInterfaceDescriptorInfo(
                                interfaceId = intf.id,
                                interfaceClass = intf.interfaceClass,
                                interfaceSubclass = intf.interfaceSubclass,
                                interfaceProtocol = intf.interfaceProtocol,
                                alternateSetting = intf.alternateSetting,
                                endpointCount = intf.endpointCount,
                                hasIsochronousOut = hasIsocOut,
                                maxPacketSizeBytes = maxPkt,
                                classLabel = clsLabel
                            )
                        }

                        val uacVer = when {
                            interfaces.any { it.interfaceProtocol == 0x30 } -> "UAC 3.0"
                            interfaces.any { it.interfaceProtocol == 0x20 } -> "UAC 2.0 (Hi-Res)"
                            else -> "UAC 1.0"
                        }

                        val hasPerm = manager.hasPermission(dev)
                        val uacParsed = if (hasPerm) {
                            parseUacDescriptors(manager, dev)
                        } else {
                            // Even before USB Host consent, read ALSA /proc/asound stream0 if world-readable
                            readAlsaUsbPlaybackCapabilities(dev.vendorId, dev.productId, dev.productName)
                                ?.let { alsa ->
                                    UacCapabilityProbe(
                                        sampleRates = alsa.sampleRates,
                                        bitResolutions = alsa.bitResolutions,
                                        maxChannels = alsa.maxChannels,
                                        usedAlsaFallback = true
                                    )
                                } ?: UacCapabilityProbe(emptyList(), emptyList())
                        }

                        val claimedIntfId = claimedExclusiveInterfaces[dev.deviceName]
                        UsbDacHardwareInfo(
                            deviceKey = dev.deviceName,
                            usbDeviceId = dev.deviceId,
                            productName = dev.productName?.takeIf { it.isNotBlank() } ?: "USB Audio DAC",
                            manufacturerName = dev.manufacturerName?.takeIf { it.isNotBlank() } ?: "USB Audio Class",
                            vendorIdHex = String.format(Locale.US, "0x%04X", dev.vendorId),
                            productIdHex = String.format(Locale.US, "0x%04X", dev.productId),
                            deviceClass = dev.deviceClass,
                            uacVersionLabel = uacVer,
                            hasPermission = hasPerm,
                            isExclusiveClaimed = claimedIntfId != null,
                            claimedInterfaceId = claimedIntfId,
                            uacDetectedSampleRates = uacParsed.sampleRates,
                            uacBitResolutions = uacParsed.bitResolutions,
                            interfaces = interfaces,
                            hasHardwareVolumeControl = uacParsed.hasHardwareVolumeControl,
                            hasHardwareMuteControl = uacParsed.hasHardwareMuteControl,
                            uacFeatureUnitId = uacParsed.uacFeatureUnitId,
                            uacFeatureAcInterfaceId = uacParsed.uacFeatureAcInterfaceId,
                            isUac2FeatureUnit = uacParsed.isUac2FeatureUnit,
                            usedAlsaFallback = uacParsed.usedAlsaFallback
                        )
                    }
                _usbHardwareDevices.value = list
            } catch (_: Throwable) {
            }
        }
    }

    private fun matchUsbHardwareForAudioDevice(
        info: AudioDeviceInfo,
        usbHardwareSnapshot: List<UsbDacHardwareInfo>
    ): UsbDacHardwareInfo? {
        if (!isUsbAudioDevice(info) || usbHardwareSnapshot.isEmpty()) return null
        val infoProd = info.productName?.toString()?.trim().orEmpty()
        val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { info.address }.getOrNull().orEmpty()
        } else {
            ""
        }
        return usbHardwareSnapshot.firstOrNull { hw ->
            val vidHex = hw.vendorIdHex.removePrefix("0x").lowercase(Locale.US)
            val pidHex = hw.productIdHex.removePrefix("0x").lowercase(Locale.US)
            val matchesAddress = address.isNotBlank() && (
                address.contains(hw.deviceKey, ignoreCase = true) ||
                    (vidHex.isNotBlank() && pidHex.isNotBlank() &&
                        address.contains(vidHex, ignoreCase = true) &&
                        address.contains(pidHex, ignoreCase = true))
                )
            val matchesName = infoProd.isNotBlank() && hw.productName.isNotBlank() && (
                hw.productName.contains(infoProd, ignoreCase = true) ||
                    infoProd.contains(hw.productName, ignoreCase = true)
                )
            matchesAddress || matchesName
        } ?: usbHardwareSnapshot.singleOrNull()
    }

    private fun extractAudioProfileCapabilities(info: AudioDeviceInfo): Triple<List<Int>, List<Int>, Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return Triple(emptyList(), emptyList(), 2)
        }
        return try {
            val profiles = info.audioProfiles
            val rates = linkedSetOf<Int>()
            val encodings = linkedSetOf<Int>()
            var maxCh = 2
            for (profile in profiles) {
                if (profile.encapsulationType != android.media.AudioProfile.AUDIO_ENCAPSULATION_TYPE_NONE) {
                    continue
                }
                if (encodingLabel(profile.format) == null) continue
                encodings.add(profile.format)
                profile.sampleRates.filter { it > 0 }.forEach { rates.add(it) }
                profile.channelMasks.forEach { mask ->
                    val count = Integer.bitCount(mask)
                    if (count in 1..16 && count > maxCh) maxCh = count
                }
            }
            Triple(rates.sorted(), encodings.toList(), maxCh)
        } catch (_: Throwable) {
            Triple(emptyList(), emptyList(), 2)
        }
    }

    private fun readAlsaUsbPlaybackCapabilities(
        vendorId: Int,
        productId: Int,
        productName: String?
    ): AlsaPlaybackCapabilities? {
        return try {
            val asoundDir = File("/proc/asound")
            if (!asoundDir.exists() || !asoundDir.isDirectory) return null
            val targetUsbId = String.format(Locale.US, "%04x:%04x", vendorId and 0xFFFF, productId and 0xFFFF)
            val cardDirs = asoundDir.listFiles { f -> f.isDirectory && f.name.startsWith("card") } ?: return null
            val cleanProd = productName?.trim().orEmpty()

            val rates = linkedSetOf<Int>()
            val bits = linkedSetOf<Int>()
            var maxChannels = 2
            var foundCardMatch = false

            for (cardDir in cardDirs) {
                val usbidFile = File(cardDir, "usbid")
                val idMatch = runCatching {
                    usbidFile.canRead() && usbidFile.readText().trim().equals(targetUsbId, ignoreCase = true)
                }.getOrDefault(false)

                val streamFiles = cardDir.listFiles { f -> f.isFile && f.name.startsWith("stream") }.orEmpty()
                for (sf in streamFiles) {
                    val content = runCatching { if (sf.canRead()) sf.readText() else null }.getOrNull() ?: continue
                    val nameMatch = cleanProd.isNotBlank() && content.contains(cleanProd, ignoreCase = true)
                    val looksLikeUsbCard = content.contains("USB Audio", ignoreCase = true) || usbidFile.exists()
                    if (idMatch || nameMatch || (!foundCardMatch && looksLikeUsbCard && targetUsbId == "0000:0000")) {
                        val parsed = parseAlsaStreamProcText(content)
                        if (parsed.sampleRates.isNotEmpty() || parsed.bitResolutions.isNotEmpty()) {
                            foundCardMatch = foundCardMatch || idMatch || nameMatch
                            rates.addAll(parsed.sampleRates)
                            bits.addAll(parsed.bitResolutions)
                            if (parsed.maxChannels > maxChannels) maxChannels = parsed.maxChannels
                        }
                    }
                }
            }

            if (rates.isEmpty() && bits.isEmpty()) {
                null
            } else {
                AlsaPlaybackCapabilities(
                    sampleRates = rates.sorted(),
                    bitResolutions = bits.sorted(),
                    maxChannels = maxChannels
                )
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseUacDescriptors(manager: UsbManager, device: UsbDevice): UacCapabilityProbe {
        val rates = linkedSetOf<Int>()
        val bits = linkedSetOf<Int>()
        var maxChannels = 2
        var usedAlsa = false
        var featureUnitId = 0
        var featureAcIfId = 0
        var hasHwVol = false
        var hasHwMute = false
        var isUac2Fu = false
        val defaultAcInterfaceId = collectDeviceInterfaces(device)
            .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_AUDIO && it.interfaceSubclass == 1 }
            ?.id ?: 0

        val conn = try {
            manager.openDevice(device)
        } catch (_: Throwable) {
            null
        }
        try {
            val raw = conn?.rawDescriptors ?: return readAlsaUsbPlaybackCapabilities(
                device.vendorId,
                device.productId,
                device.productName
            )?.let { alsa ->
                UacCapabilityProbe(
                    sampleRates = alsa.sampleRates,
                    bitResolutions = alsa.bitResolutions,
                    maxChannels = alsa.maxChannels,
                    usedAlsaFallback = true
                )
            } ?: UacCapabilityProbe(emptyList(), emptyList())

            val parsedRaw = parseRawUacDescriptorBytes(raw)
            rates.addAll(parsedRaw.sampleRates)
            bits.addAll(parsedRaw.bitResolutions)
            maxChannels = parsedRaw.maxChannels
            featureUnitId = parsedRaw.uacFeatureUnitId
            featureAcIfId = parsedRaw.uacFeatureAcInterfaceId
            hasHwVol = parsedRaw.hasHardwareVolumeControl
            hasHwMute = parsedRaw.hasHardwareMuteControl
            isUac2Fu = parsedRaw.isUac2FeatureUnit

            // Query UAC 2.0 hardware clock ranges via USB Host controlTransfer (GET_RANGE -> ALSA -> GET_CUR fallback)
            var gotUac2RangeRates = false
            if (parsedRaw.uac2ClockIds.isNotEmpty()) {
                val curBuf = ByteArray(4)
                for (clockId in parsedRaw.uac2ClockIds) {
                    val acIfId = parsedRaw.uac2ClockAcInterfaceMap[clockId] ?: defaultAcInterfaceId
                    val wIndex = (clockId shl 8) or (acIfId and 0xFF)
                    var rangeBuf = ByteArray(256)
                    var transferred = tryTransferClockRange(conn, wIndex, rangeBuf)
                    if (transferred < 0) {
                        rangeBuf = ByteArray(64)
                        transferred = tryTransferClockRange(conn, wIndex, rangeBuf)
                    }
                    if (transferred >= 2) {
                        val numSubRanges = (rangeBuf[0].toInt() and 0xFF) or
                            ((rangeBuf[1].toInt() and 0xFF) shl 8)
                        val expectedBytes = 2 + numSubRanges * 12
                        if (numSubRanges in 1..64 && expectedBytes > rangeBuf.size && transferred == rangeBuf.size) {
                            val bigger = ByteArray(expectedBytes.coerceAtMost(1024))
                            val biggerRead = tryTransferClockRange(conn, wIndex, bigger)
                            if (biggerRead > transferred) {
                                rangeBuf = bigger
                                transferred = biggerRead
                            }
                        }
                        var pos = 2
                        for (subIdx in 0 until numSubRanges) {
                            if (pos + 11 >= transferred) break
                            val minHz = read32Le(rangeBuf, pos)
                            val maxHz = read32Le(rangeBuf, pos + 4)
                            val resHz = read32Le(rangeBuf, pos + 8)
                            if (minHz in 8000..768000 && maxHz in minHz..768000) {
                                gotUac2RangeRates = true
                                if (minHz == maxHz || resHz == 0) {
                                    rates.add(minHz)
                                    rates.add(maxHz)
                                } else {
                                    STANDARD_AUDIOPHILE_RATES
                                        .filter { it in minHz..maxHz }
                                        .forEach { rates.add(it) }
                                    rates.add(minHz)
                                    rates.add(maxHz)
                                }
                            }
                            pos += 12
                        }
                    }
                    if (!gotUac2RangeRates) {
                        val curLen = try {
                            conn.controlTransfer(
                                /* requestType = */ 0xA1,
                                /* request = */ 0x01,     // UAC2 CUR
                                /* value = */ 0x0100,     // CS_SAM_FREQ_CONTROL
                                /* index = */ wIndex,
                                curBuf,
                                curBuf.size,
                                500
                            )
                        } catch (_: Throwable) {
                            -1
                        }
                        if (curLen >= 4) {
                            val curHz = read32Le(curBuf, 0)
                            if (curHz in 8000..768000) rates.add(curHz)
                        }
                    }
                }
            }

            // Merge ALSA /proc/asound playback table whenever readable (captures full S16/S24/S32 & Rates when snd-usb-audio holds ep0 control)
            readAlsaUsbPlaybackCapabilities(device.vendorId, device.productId, device.productName)?.let { alsa ->
                usedAlsa = true
                rates.addAll(alsa.sampleRates)
                bits.addAll(alsa.bitResolutions)
                if (alsa.maxChannels > maxChannels) maxChannels = alsa.maxChannels
            }
        } catch (_: Throwable) {
        } finally {
            try {
                conn?.close()
            } catch (_: Throwable) {
            }
        }
        return UacCapabilityProbe(
            sampleRates = rates.sorted(),
            bitResolutions = bits.sorted(),
            maxChannels = maxChannels,
            usedAlsaFallback = usedAlsa,
            uacFeatureUnitId = featureUnitId,
            uacFeatureAcInterfaceId = featureAcIfId,
            hasHardwareVolumeControl = hasHwVol,
            hasHardwareMuteControl = hasHwMute,
            isUac2FeatureUnit = isUac2Fu
        )
    }

    private fun tryTransferClockRange(
        conn: UsbDeviceConnection,
        wIndex: Int,
        buf: ByteArray
    ): Int {
        return try {
            conn.controlTransfer(
                /* requestType = */ 0xA1, // Device-to-Host | Class | Interface
                /* request = */ 0x02,     // UAC2 RANGE
                /* value = */ 0x0100,     // CS_SAM_FREQ_CONTROL (0x01) << 8
                /* index = */ wIndex,
                buf,
                buf.size,
                500
            )
        } catch (_: Throwable) {
            -1
        }
    }

    fun refreshHalAndVolumeDiagnosticsSync() {
        val am = audioManager ?: return
        val hw = _usbHardwareDevices.value.firstOrNull()
        val halRate = runCatching {
            am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
        }.getOrNull() ?: 48000
        val halFrames = runCatching {
            am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()
        }.getOrNull() ?: 0
        val curVol = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(10)
        val maxVol = runCatching { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(15).coerceAtLeast(1)
        val streamMuted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching { am.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrDefault(false)
        } else {
            curVol == 0
        }
        val audioModeLabel = when (runCatching { am.mode }.getOrDefault(AudioManager.MODE_NORMAL)) {
            AudioManager.MODE_RINGTONE -> "RINGTONE"
            AudioManager.MODE_IN_CALL -> "IN_CALL"
            AudioManager.MODE_IN_COMMUNICATION -> "IN_COMMUNICATION"
            else -> "NORMAL (MEDIA)"
        }
        val outputs = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrDefault(emptyArray())
        val wiredConnected = outputs.any { isAuxWiredDevice(it) }
        val btConnected = outputs.any { isBluetoothHeadphoneDevice(it) }

        _halDiagnostics.value = HalSystemDiagnostics(
            halOutputSampleRateHz = halRate,
            halFramesPerBuffer = halFrames,
            mediaStreamVolume = curVol,
            mediaStreamMaxVolume = maxVol,
            mediaStreamMuted = streamMuted,
            audioModeLabel = audioModeLabel,
            musicActive = runCatching { am.isMusicActive }.getOrDefault(false),
            wiredHeadsetConnected = wiredConnected,
            bluetoothA2dpConnected = btConnected,
            supportsAudioMixerAttributesApi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )

        var uacVolSupported = hw?.hasHardwareVolumeControl == true && hw.hasPermission
        var uacMuteSupported = hw?.hasHardwareMuteControl == true && hw.hasPermission
        var effectivePercent = ((curVol.toFloat() / maxVol.toFloat()) * 100f).toInt().coerceIn(0, 100)
        var effectiveMuted = streamMuted
        var minDbLabel = "-64.0 dB"
        var maxDbLabel = "0.0 dB"
        var curDbLabel = formatUacDb((effectivePercent - 100) * 64 / 100)
        var sourceLabel = if (hw != null) "Android Media USB Volume" else "Android Media Volume"

        if (hw != null && hw.hasPermission && hw.uacFeatureUnitId > 0) {
            val usbDev = usbManager?.deviceList?.get(hw.deviceKey)
            if (usbDev != null) {
                val uacVolResult = readUacVolumeRangeAndCurrent(usbDev, hw)
                if (uacVolResult != null) {
                    uacVolSupported = uacVolResult.volumeReadable
                    uacMuteSupported = uacVolResult.muteReadable
                    if (uacVolResult.volumeReadable) {
                        effectivePercent = uacVolResult.percent
                        minDbLabel = uacVolResult.minDbLabel
                        maxDbLabel = uacVolResult.maxDbLabel
                        curDbLabel = uacVolResult.curDbLabel
                        sourceLabel = "USB UAC Hardware Feature Unit #${hw.uacFeatureUnitId}"
                    }
                    if (uacVolResult.muteReadable) {
                        effectiveMuted = uacVolResult.muted
                    }
                }
            }
        }

        _usbHardwareVolume.value = UsbHardwareVolumeState(
            deviceKey = hw?.deviceKey.orEmpty(),
            hasUacHardwareVolume = uacVolSupported,
            hasUacHardwareMute = uacMuteSupported,
            volumePercent = effectivePercent,
            isMuted = effectiveMuted,
            minDbLabel = minDbLabel,
            maxDbLabel = maxDbLabel,
            currentDbLabel = curDbLabel,
            systemMediaVolume = curVol,
            systemMediaMaxVolume = maxVol,
            isSystemMuted = streamMuted,
            controlSourceLabel = sourceLabel
        )
    }

    private data class UacVolumeProbeResult(
        val volumeReadable: Boolean,
        val muteReadable: Boolean,
        val percent: Int,
        val muted: Boolean,
        val minDbLabel: String,
        val maxDbLabel: String,
        val curDbLabel: String,
        val rawMin: Int,
        val rawMax: Int
    )

    private fun readUacVolumeRangeAndCurrent(
        device: UsbDevice,
        hw: UsbDacHardwareInfo
    ): UacVolumeProbeResult? {
        val manager = usbManager ?: return null
        val conn = runCatching { manager.openDevice(device) }.getOrNull() ?: return null
        return try {
            val wIndex = (hw.uacFeatureUnitId shl 8) or (hw.uacFeatureAcInterfaceId and 0xFF)
            var minRaw = -16384 // -64 dB in 1/256 dB
            var maxRaw = 0
            var curRaw = 0
            var volOk = false
            val buf2 = ByteArray(2)

            val tryChannels = intArrayOf(0x0200, 0x0201)
            for (wValue in tryChannels) {
                if (hw.isUac2FeatureUnit) {
                    val rangeBuf = ByteArray(8)
                    val rLen = conn.controlTransfer(0xA1, 0x02, wValue, wIndex, rangeBuf, rangeBuf.size, 300)
                    val cLen = conn.controlTransfer(0xA1, 0x01, wValue, wIndex, buf2, buf2.size, 300)
                    if (rLen >= 6 && cLen >= 2) {
                        minRaw = (rangeBuf[2].toInt() and 0xFF) or (rangeBuf[3].toInt() shl 8)
                        maxRaw = (rangeBuf[4].toInt() and 0xFF) or (rangeBuf[5].toInt() shl 8)
                        curRaw = (buf2[0].toInt() and 0xFF) or (buf2[1].toInt() shl 8)
                        volOk = maxRaw > minRaw
                        if (volOk) break
                    }
                } else {
                    val minLen = conn.controlTransfer(0xA1, 0x82, wValue, wIndex, buf2, 2, 300)
                    val minVal = (buf2[0].toInt() and 0xFF) or (buf2[1].toInt() shl 8)
                    val maxLen = conn.controlTransfer(0xA1, 0x83, wValue, wIndex, buf2, 2, 300)
                    val maxVal = (buf2[0].toInt() and 0xFF) or (buf2[1].toInt() shl 8)
                    val curLen = conn.controlTransfer(0xA1, 0x81, wValue, wIndex, buf2, 2, 300)
                    val curVal = (buf2[0].toInt() and 0xFF) or (buf2[1].toInt() shl 8)
                    if (minLen >= 2 && maxLen >= 2 && curLen >= 2 && maxVal > minVal) {
                        minRaw = minVal
                        maxRaw = maxVal
                        curRaw = curVal
                        volOk = true
                        break
                    }
                }
            }

            var muteOk = false
            var muted = false
            val buf1 = ByteArray(1)
            val mReq = if (hw.isUac2FeatureUnit) 0x01 else 0x81
            if (conn.controlTransfer(0xA1, mReq, 0x0100, wIndex, buf1, 1, 300) >= 1) {
                muteOk = true
                muted = (buf1[0].toInt() and 0xFF) != 0
            } else if (conn.controlTransfer(0xA1, mReq, 0x0101, wIndex, buf1, 1, 300) >= 1) {
                muteOk = true
                muted = (buf1[0].toInt() and 0xFF) != 0
            }

            val pct = if (volOk && maxRaw > minRaw) {
                (((curRaw - minRaw).toFloat() / (maxRaw - minRaw).toFloat()) * 100f).toInt().coerceIn(0, 100)
            } else 100

            UacVolumeProbeResult(
                volumeReadable = volOk,
                muteReadable = muteOk,
                percent = pct,
                muted = muted,
                minDbLabel = formatUacRaw256Db(minRaw),
                maxDbLabel = formatUacRaw256Db(maxRaw),
                curDbLabel = formatUacRaw256Db(curRaw),
                rawMin = minRaw,
                rawMax = maxRaw
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { conn.close() }
        }
    }

    private fun formatUacDb(db: Int): String = String.format(Locale.US, "%+.1f dB", db.toFloat())

    private fun formatUacRaw256Db(rawSigned16: Int): String {
        val db = rawSigned16 / 256.0
        return String.format(Locale.US, "%.1f dB", db)
    }

    fun applyUsbHardwareVolumePercent(
        percent: Int,
        syncSystemMediaVolume: Boolean
    ) {
        val clamped = percent.coerceIn(0, 100)
        scope.launch {
            val am = audioManager
            val hw = _usbHardwareDevices.value.firstOrNull()
            var wroteUac = false

            if (hw != null && hw.hasPermission && hw.uacFeatureUnitId > 0) {
                val dev = usbManager?.deviceList?.get(hw.deviceKey)
                if (dev != null) {
                    val range = readUacVolumeRangeAndCurrent(dev, hw)
                    if (range != null && range.volumeReadable && range.rawMax > range.rawMin) {
                        val targetRaw = range.rawMin + ((range.rawMax - range.rawMin) * clamped / 100)
                        val payload = byteArrayOf((targetRaw and 0xFF).toByte(), ((targetRaw ushr 8) and 0xFF).toByte())
                        val wIndex = (hw.uacFeatureUnitId shl 8) or (hw.uacFeatureAcInterfaceId and 0xFF)
                        val conn = runCatching { usbManager.openDevice(dev) }.getOrNull()
                        if (conn != null) {
                            try {
                                val r0 = conn.controlTransfer(0x21, 0x01, 0x0200, wIndex, payload, 2, 300)
                                val r1 = conn.controlTransfer(0x21, 0x01, 0x0201, wIndex, payload, 2, 300)
                                val r2 = conn.controlTransfer(0x21, 0x01, 0x0202, wIndex, payload, 2, 300)
                                wroteUac = r0 >= 0 || r1 >= 0 || r2 >= 0
                            } catch (_: Throwable) {
                            } finally {
                                runCatching { conn.close() }
                            }
                        }
                    }
                }
            }

            if (am != null && (syncSystemMediaVolume || !wroteUac)) {
                runCatching {
                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val targetIdx = ((clamped / 100f) * maxVol).toInt().coerceIn(0, maxVol)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
                }
            }

            refreshHalAndVolumeDiagnosticsSync()
            _lastEventLog.value = if (wroteUac) {
                "USB DAC UAC Hardware Gain set to $clamped%"
            } else {
                "Media USB Volume set to $clamped%"
            }
        }
    }

    fun applyUsbHardwareMute(
        muted: Boolean,
        syncSystemMediaVolume: Boolean
    ) {
        scope.launch {
            val am = audioManager
            val hw = _usbHardwareDevices.value.firstOrNull()
            var wroteUacMute = false

            if (hw != null && hw.hasPermission && hw.uacFeatureUnitId > 0) {
                val dev = usbManager?.deviceList?.get(hw.deviceKey)
                if (dev != null) {
                    val payload = byteArrayOf(if (muted) 1 else 0)
                    val wIndex = (hw.uacFeatureUnitId shl 8) or (hw.uacFeatureAcInterfaceId and 0xFF)
                    val conn = runCatching { usbManager.openDevice(dev) }.getOrNull()
                    if (conn != null) {
                        try {
                            val r0 = conn.controlTransfer(0x21, 0x01, 0x0100, wIndex, payload, 1, 300)
                            val r1 = conn.controlTransfer(0x21, 0x01, 0x0101, wIndex, payload, 1, 300)
                            wroteUacMute = r0 >= 0 || r1 >= 0
                        } catch (_: Throwable) {
                        } finally {
                            runCatching { conn.close() }
                        }
                    }
                }
            }

            if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && (syncSystemMediaVolume || !wroteUacMute)) {
                runCatching {
                    am.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        if (muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE,
                        0
                    )
                }
            }

            refreshHalAndVolumeDiagnosticsSync()
            _lastEventLog.value = if (muted) {
                if (wroteUacMute) "USB DAC Hardware Muted" else "Media USB Audio Muted"
            } else {
                if (wroteUacMute) "USB DAC Hardware Unmuted" else "Media USB Audio Unmuted"
            }
        }
    }

    fun requestUsbPermission(deviceKey: String) {
        try {
            val manager = usbManager ?: return
            val device = manager.deviceList[deviceKey] ?: return
            if (manager.hasPermission(device)) {
                _lastEventLog.value = "USB permission already granted for ${device.productName ?: deviceKey}"
                refreshAll()
                return
            }
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(context, device.deviceId, intent, flags)
            manager.requestPermission(device, pendingIntent)
            _lastEventLog.value = "Requesting USB Host permission for ${device.productName ?: deviceKey}..."
        } catch (t: Throwable) {
            _lastEventLog.value = "USB permission request failed: ${t.localizedMessage ?: "Unavailable"}"
        }
    }

    fun claimExclusiveUsbAccess(
        deviceKey: String,
        targetSampleRateHz: Int = 0,
        targetBitDepthBits: Int = 0,
        enableBitPerfectMixer: Boolean = true
    ): Boolean = synchronized(usbClaimLock) {
        val manager = usbManager ?: return false
        val device = manager.deviceList[deviceKey] ?: return false
        if (!manager.hasPermission(device)) {
            requestUsbPermission(deviceKey)
            return false
        }

        val streamingIntf = findBestAudioStreamingInterface(device)
        if (streamingIntf == null) {
            _lastEventLog.value = "No USB Audio Streaming interface found on ${device.productName}"
            return false
        }

        // Open UsbDeviceConnection briefly to validate host access and inspect UAC hardware descriptors,
        // then close it cleanly without detaching snd-usb-audio so AudioHAL bit-perfect PCM transport stays active.
        val conn = try {
            manager.openDevice(device)
        } catch (_: Throwable) {
            null
        }
        if (conn == null) {
            _lastEventLog.value = "Failed to open USB Host connection for ${device.productName}"
            return false
        }
        val hasRawDescriptors = (conn.rawDescriptors?.isNotEmpty() == true)
        try {
            conn.close()
        } catch (_: Throwable) {
        }
        if (!hasRawDescriptors) {
            _lastEventLog.value = "USB descriptor handshake failed for ${device.productName}"
            return false
        }

        claimedExclusiveInterfaces[deviceKey] = streamingIntf.id
        selectUsbEndpointMatching(device)
        val bitPerfectLocked = if (enableBitPerfectMixer) {
            configureBitPerfectMixer(
                enable = true,
                targetSampleRateHz = targetSampleRateHz,
                targetBitDepthBits = targetBitDepthBits
            )
        } else {
            clearBitPerfectMixer()
            false
        }
        _lastEventLog.value = if (bitPerfectLocked) {
            "Bit-Perfect Exclusive USB DAC active on ${device.productName} (UAC #${streamingIntf.id})"
        } else if (enableBitPerfectMixer) {
            "Exclusive Direct USB HAL route active on ${device.productName} (UAC #${streamingIntf.id})"
        } else {
            "Exclusive USB Host lock active on ${device.productName} • Shared HAL + Effects Ready (UAC #${streamingIntf.id})"
        }
        _routeEpoch.update { it + 1L }
        refreshAll()
        return true
    }

    fun releaseExclusiveUsbAccess(deviceKey: String) {
        val removed = synchronized(usbClaimLock) { claimedExclusiveInterfaces.remove(deviceKey) }
        if (removed == null) return
        clearBitPerfectMixer()
        _routeEpoch.update { it + 1L }
        _lastEventLog.value = "Released exclusive USB Bit-Perfect lock (restored Android Audio Mixer)"
        refreshUsbHardwareDevicesAsync()
    }

    fun releaseAllExclusiveConnections() {
        claimedExclusiveInterfaces.keys.toList().forEach { key ->
            releaseExclusiveUsbAccess(key)
        }
    }

    fun configureBitPerfectMixer(
        enable: Boolean,
        targetSampleRateHz: Int,
        targetBitDepthBits: Int
    ): Boolean {
        if (!enable || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            clearBitPerfectMixer()
            _activeBitPerfectStatus.value = if (enable) {
                "HAL Direct Route (API <34)"
            } else {
                "Standard Mixer"
            }
            return false
        }

        val manager = audioManager ?: return false
        val targetDevice = getSelectedAudioDeviceInfo()
        if (targetDevice == null || !isUsbAudioDevice(targetDevice)) {
            clearBitPerfectMixer()
            _activeBitPerfectStatus.value = "Waiting for USB DAC"
            return false
        }

        return try {
            val supported = manager.getSupportedMixerAttributes(targetDevice)
            val allBitPerfect = supported.filter {
                it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
            }
            val stereoPreferred = allBitPerfect.filter {
                it.format.channelMask == AudioFormat.CHANNEL_OUT_STEREO ||
                    it.format.channelCount == 2
            }.ifEmpty { allBitPerfect }

            if (stereoPreferred.isEmpty()) {
                _activeBitPerfectStatus.value = "Direct USB HAL (No BP Attr)"
                false
            } else {
                val desiredEncoding = when (targetBitDepthBits) {
                    16 -> AudioFormat.ENCODING_PCM_16BIT
                    24 -> AudioFormat.ENCODING_PCM_24BIT_PACKED
                    32 -> AudioFormat.ENCODING_PCM_32BIT
                    33 -> AudioFormat.ENCODING_PCM_FLOAT
                    else -> null
                }

                val bestMatch = pickBestBitPerfectAttributes(
                    candidates = stereoPreferred,
                    targetSampleRateHz = targetSampleRateHz,
                    desiredEncoding = desiredEncoding
                )

                if (activeBitPerfectDevice?.id == targetDevice.id &&
                    activeBitPerfectRateHz == bestMatch.format.sampleRate &&
                    activeBitPerfectEncoding == bestMatch.format.encoding
                ) {
                    return true
                }

                val applied = manager.setPreferredMixerAttributes(
                    mediaAttributes,
                    targetDevice,
                    bestMatch
                )
                if (applied) {
                    activeBitPerfectDevice = targetDevice
                    activeBitPerfectRateHz = bestMatch.format.sampleRate
                    activeBitPerfectEncoding = bestMatch.format.encoding
                    val khz = bestMatch.format.sampleRate / 1000.0
                    val rateTxt = if (khz % 1.0 == 0.0) {
                        "${khz.toInt()} kHz"
                    } else {
                        String.format(Locale.US, "%.1f kHz", khz)
                    }
                    val encTxt = encodingLabel(bestMatch.format.encoding) ?: "PCM"
                    _activeBitPerfectStatus.value = "BIT-PERFECT • $rateTxt • $encTxt"
                    _lastEventLog.value = "Locked Bit-Perfect USB HAL: $rateTxt / $encTxt"
                } else {
                    _activeBitPerfectStatus.value = "HAL Bit-Perfect Rejected"
                }
                applied
            }
        } catch (_: Throwable) {
            _activeBitPerfectStatus.value = "HAL Mixer Fallback"
            false
        }
    }

    private fun encodingPriorityRank(encoding: Int, desiredEncoding: Int?): Int {
        if (desiredEncoding != null && encoding == desiredEncoding) return 0
        return when (encoding) {
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 1
            AudioFormat.ENCODING_PCM_32BIT -> 2
            AudioFormat.ENCODING_PCM_FLOAT -> 3
            AudioFormat.ENCODING_PCM_16BIT -> 4
            else -> 5
        }
    }

    fun getActiveBitPerfectRateHz(): Int = activeBitPerfectRateHz

    fun getActiveBitPerfectEncoding(): Int = activeBitPerfectEncoding

    fun getActiveBitPerfectBitDepthBits(): Int {
        return when (activeBitPerfectEncoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 16
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
            AudioFormat.ENCODING_PCM_32BIT -> 32
            AudioFormat.ENCODING_PCM_FLOAT -> 33
            else -> 0
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun pickBestBitPerfectAttributes(
        candidates: List<AudioMixerAttributes>,
        targetSampleRateHz: Int,
        desiredEncoding: Int?
    ): AudioMixerAttributes {
        if (targetSampleRateHz > 0) {
            val exactRateMatches = candidates.filter { it.format.sampleRate == targetSampleRateHz }
            exactRateMatches.minByOrNull { encodingPriorityRank(it.format.encoding, desiredEncoding) }
                ?.let { return it }

            // Integer multiple of the clock family (e.g. 44.1k->88.2k/176.4k or 48k->96k/192k)
            val is441Family = targetSampleRateHz % 44100 == 0
            val familyCandidates = candidates.filter {
                if (is441Family) it.format.sampleRate % 44100 == 0 else it.format.sampleRate % 48000 == 0
            }
            val atOrAbove = familyCandidates.filter { it.format.sampleRate >= targetSampleRateHz }
            val closestUpRate = atOrAbove.minOfOrNull { it.format.sampleRate }
            if (closestUpRate != null) {
                atOrAbove.filter { it.format.sampleRate == closestUpRate }
                    .minByOrNull { encodingPriorityRank(it.format.encoding, desiredEncoding) }
                    ?.let { return it }
            }
            val maxFamilyRate = familyCandidates.maxOfOrNull { it.format.sampleRate }
            if (maxFamilyRate != null) {
                familyCandidates.filter { it.format.sampleRate == maxFamilyRate }
                    .minByOrNull { encodingPriorityRank(it.format.encoding, desiredEncoding) }
                    ?.let { return it }
            }
        }
        if (desiredEncoding != null) {
            candidates.filter { it.format.encoding == desiredEncoding }
                .maxByOrNull { it.format.sampleRate }
                ?.let { return it }
        }
        return candidates
            .sortedWith(
                compareBy<AudioMixerAttributes>(
                    { if (it.format.sampleRate in listOf(96000, 192000, 88200, 176400, 48000, 44100)) 0 else 1 },
                    { encodingPriorityRank(it.format.encoding, desiredEncoding) }
                ).thenByDescending { it.format.sampleRate }
            )
            .first()
    }

    fun buildHardwareTelemetryScanSnapshot(customDeviceOverride: String? = null): HardwareScanSnapshot {
        val route = _activeOutputRoute.value
        val endpoints = _outputEndpoints.value
        val activeEp = endpoints.firstOrNull { it.deviceId == route.deviceId }
            ?: endpoints.firstOrNull { it.isSelected }
            ?: endpoints.firstOrNull()
        val usbHw = _usbHardwareDevices.value.firstOrNull()

        val targetName = customDeviceOverride?.trim()?.takeIf { it.isNotBlank() }
            ?: activeEp?.productName?.takeIf { it.isNotBlank() }
            ?: route.detectedDeviceName

        val typeCode = activeEp?.typeCode ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        val category = classifyAnythingOutputCategory(typeCode, targetName)

        val halSampleRate = runCatching {
            audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
        }.getOrNull() ?: 48000
        val halFramesPerBuffer = runCatching {
            audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()
        }.getOrNull() ?: 0

        val ratesStr = activeEp?.supportedSampleRates?.takeIf { it.isNotEmpty() }
            ?.joinToString(", ") { "${it}Hz" } ?: "${halSampleRate}Hz"
        val encStr = activeEp?.supportedEncodings?.takeIf { it.isNotEmpty() }
            ?.joinToString(", ") ?: "16-bit PCM, 32-bit Float"
        val channels = activeEp?.maxChannels ?: 2
        val bitPerfectCap = activeEp?.supportsBitPerfectMixer == true

        val summary = buildString {
            append("Output: $targetName [$category]")
            append(" | HAL Type: ${activeEp?.typeLabel ?: route.typeLabel}")
            append(" | Max Ch: $channels")
            append(" | Mixer: ${halSampleRate}Hz")
            if (halFramesPerBuffer > 0) append(" (${halFramesPerBuffer} frames)")
            append(" | Supported Rates: $ratesStr")
            append(" | Formats: $encStr")
            if (bitPerfectCap) append(" | Bit-Perfect USB HAL Ready")
            usbHw?.let { usb ->
                append(" | USB VID/PID: ${usb.vendorIdHex}:${usb.productIdHex} (${usb.uacVersionLabel}, UAC Rates=${usb.uacDetectedSampleRates.joinToString("/")})")
            }
            if (endpoints.size > 1) {
                append(" | All Active Endpoints: ${endpoints.joinToString("; ") { "${it.productName} (${it.typeLabel})" }}")
            }
        }
        return HardwareScanSnapshot(
            targetDeviceName = targetName,
            categoryLabel = category,
            shortUiBadge = "$category • ${activeEp?.maxSupportedSampleRateHz?.div(1000) ?: (halSampleRate / 1000)}kHz • ${channels}ch${usbHw?.let { " • USB ${it.vendorIdHex}:${it.productIdHex}" } ?: ""}",
            fullTelemetryText = summary,
            isHeadphoneOrEarbud = route.isHeadphone ||
                category.contains("Earbud", ignoreCase = true) ||
                category.contains("Headphone", ignoreCase = true)
        )
    }

    data class HardwareScanSnapshot(
        val targetDeviceName: String,
        val categoryLabel: String,
        val shortUiBadge: String,
        val fullTelemetryText: String,
        val isHeadphoneOrEarbud: Boolean
    )

    fun clearBitPerfectMixer() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activeBitPerfectDevice?.let { dev ->
                try {
                    audioManager?.clearPreferredMixerAttributes(mediaAttributes, dev)
                } catch (_: Throwable) {
                }
            }
        }
        activeBitPerfectDevice = null
        activeBitPerfectRateHz = 0
        activeBitPerfectEncoding = 0
        _activeBitPerfectStatus.value = "Standard Mixer"
    }

    fun getMaxHardwareSampleRateHz(): Int {
        val activeEp = _outputEndpoints.value.firstOrNull { it.isSelected }
            ?: _outputEndpoints.value.firstOrNull()
        val epMax = activeEp?.maxSupportedSampleRateHz ?: 0
        val uacMax = _usbHardwareDevices.value.maxOfOrNull { it.uacDetectedSampleRates.maxOrNull() ?: 0 } ?: 0
        val bpMax = activeBitPerfectRateHz
        return maxOf(epMax, uacMax, bpMax).coerceIn(48000, 384000)
    }

    fun resolvePipelinePcmSampleRate(
        requestedHz: Int,
        sourceHz: Int,
        bitPerfectMode: Boolean,
        runtimeCapHz: Int = 384000
    ): Int {
        val hwMax = getMaxHardwareSampleRateHz().coerceAtMost(runtimeCapHz.coerceIn(48000, 384000))
        return HiResSampleRateProcessor.computeTargetOutputRate(
            sourceRateHz = sourceHz,
            requestedTargetHz = requestedHz,
            maxHardwareRateHz = hwMax,
            bitPerfectMode = bitPerfectMode
        )
    }

    fun negotiateHardwareSampleRate(requestedHz: Int, sourceHz: Int): Int {
        val desired = if (requestedHz > 0) requestedHz else sourceHz.coerceAtLeast(44100)
        val device = getSelectedAudioDeviceInfo()
        val (profileRates, _, _) = if (device != null) {
            extractAudioProfileCapabilities(device)
        } else {
            Triple(emptyList(), emptyList(), 2)
        }
        val bpCap = if (device != null) {
            queryBitPerfectCapabilities(device)
        } else {
            BitPerfectHardwareCapabilities()
        }
        val activeEp = _outputEndpoints.value.firstOrNull {
            device != null && it.deviceId == device.id
        } ?: _outputEndpoints.value.firstOrNull { it.isSelected }
        val uacRates = if (device != null) {
            matchUsbHardwareForAudioDevice(device, _usbHardwareDevices.value)?.uacDetectedSampleRates.orEmpty()
        } else {
            emptyList()
        }
        val deviceRates = (
            device?.sampleRates?.filter { it > 0 }.orEmpty() +
                profileRates +
                bpCap.bitPerfectRates +
                activeEp?.supportedSampleRates.orEmpty() +
                uacRates
            ).distinct()
        val bitPerfectRates = bpCap.bitPerfectRates
        if (deviceRates.contains(desired) || bitPerfectRates.contains(desired)) {
            return desired
        }
        if (deviceRates.isNotEmpty()) {
            val is441Family = desired % 44100 == 0
            val sameFamily = deviceRates.filter {
                it <= desired && (if (is441Family) it % 44100 == 0 else it % 48000 == 0)
            }
            sameFamily.maxOrNull()?.let { return it }
            deviceRates.filter { it <= desired }.maxOrNull()?.let { return it }
            return deviceRates.maxOrNull() ?: 48000
        }
        if (isSafeAudioTrackProbeRate(desired) && (
                canOpenAudioTrack(desired, AudioFormat.ENCODING_PCM_FLOAT) ||
                    canOpenAudioTrack(desired, AudioFormat.ENCODING_PCM_16BIT)
                )
        ) {
            return desired
        }
        val fallbackOrder = listOf(desired, 384000, 352800, 192000, 176400, 96000, 88200, 48000, 44100).distinct()
        for (rate in fallbackOrder) {
            if (isSafeAudioTrackProbeRate(rate) && canOpenAudioTrack(rate, AudioFormat.ENCODING_PCM_16BIT)) {
                return rate
            }
        }
        return 48000
    }

    private data class BitPerfectHardwareCapabilities(
        val bitPerfectRates: List<Int> = emptyList(),
        val encodings: List<Int> = emptyList(),
        val maxChannels: Int = 2
    )

    private fun encodingSortOrder(label: String): Int = when {
        label.startsWith("16") -> 0
        label.startsWith("24") -> 1
        label.startsWith("32-bit PCM") -> 2
        label.startsWith("32-bit Float") -> 3
        label.contains("DSD", ignoreCase = true) -> 4
        else -> 5
    }

    fun canOpenAudioTrack(sampleRateHz: Int, encoding: Int): Boolean {
        val dev = runCatching { getSelectedAudioDeviceInfo() }.getOrNull()
        val matchingUsbHw = if (dev != null) {
            matchUsbHardwareForAudioDevice(dev, _usbHardwareDevices.value)
        } else {
            null
        }
        if (!isSafeAudioTrackProbeRate(sampleRateHz)) {
            if (sampleRateHz !in 8000..384000 || dev == null) return false
            val (profileRates, profileEncodings, _) = extractAudioProfileCapabilities(dev)
            val bpCap = queryBitPerfectCapabilities(dev)
            val uacRates = matchingUsbHw?.uacDetectedSampleRates.orEmpty()
            val uacEncodings = matchingUsbHw?.uacBitResolutions.orEmpty().mapNotNull { bitsToAndroidEncoding(it) }
            val rateSupported = dev.sampleRates.contains(sampleRateHz) ||
                profileRates.contains(sampleRateHz) ||
                uacRates.contains(sampleRateHz) ||
                bpCap.bitPerfectRates.contains(sampleRateHz)
            if (!rateSupported) return false
            val encodings = (dev.encodings.toList() + profileEncodings + bpCap.encodings + uacEncodings).distinct()
            return encodings.isEmpty() || encodings.contains(encoding)
        }
        val minBufOk = try {
            AudioTrack.getMinBufferSize(
                sampleRateHz,
                AudioFormat.CHANNEL_OUT_STEREO,
                encoding
            ) > 0
        } catch (_: Throwable) {
            false
        }
        if (minBufOk) return true
        if (dev == null) return false
        val (profileRates, profileEncodings, _) = extractAudioProfileCapabilities(dev)
        val bpCap = queryBitPerfectCapabilities(dev)
        val uacRates = matchingUsbHw?.uacDetectedSampleRates.orEmpty()
        val uacEncodings = matchingUsbHw?.uacBitResolutions.orEmpty().mapNotNull { bitsToAndroidEncoding(it) }
        val allRates = dev.sampleRates.toList() + profileRates + bpCap.bitPerfectRates + uacRates
        val allEncodings = dev.encodings.toList() + profileEncodings + bpCap.encodings + uacEncodings
        return allRates.contains(sampleRateHz) && allEncodings.contains(encoding)
    }

    private fun bitsToAndroidEncoding(bits: Int): Int? = when (bits) {
        16 -> AudioFormat.ENCODING_PCM_16BIT
        24 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) AudioFormat.ENCODING_PCM_24BIT_PACKED else null
        32 -> AudioFormat.ENCODING_PCM_32BIT
        33 -> AudioFormat.ENCODING_PCM_FLOAT
        else -> null
    }

    private fun probeSupportedSampleRates(
        info: AudioDeviceInfo,
        precomputedBitPerfectRates: List<Int>? = null
    ): List<Int> {
        val bpRates = precomputedBitPerfectRates ?: queryBitPerfectRates(info)
        val (profileRates, _, _) = extractAudioProfileCapabilities(info)
        val reported = (info.sampleRates.filter { it > 0 } + profileRates + bpRates)
            .distinct()
            .sorted()
        if (reported.isNotEmpty()) return reported
        return probedRatesCache.getOrPut(info.id) {
            val halRate = runCatching {
                audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
            }.getOrNull()?.takeIf { it in 8000..384000 } ?: 48000
            listOf(halRate)
        }
    }

    private fun queryBitPerfectRates(info: AudioDeviceInfo): List<Int> {
        return queryBitPerfectCapabilities(info).bitPerfectRates
    }

    private fun queryBitPerfectCapabilities(info: AudioDeviceInfo): BitPerfectHardwareCapabilities {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return BitPerfectHardwareCapabilities()
        if (!isUsbAudioDevice(info)) return BitPerfectHardwareCapabilities()
        val manager = audioManager ?: return BitPerfectHardwareCapabilities()
        return try {
            val bpAttrs = manager.getSupportedMixerAttributes(info)
                .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
            val bpRates = linkedSetOf<Int>()
            val encodings = linkedSetOf<Int>()
            var maxCh = 2
            for (attr in bpAttrs) {
                val fmt = attr.format
                if (fmt.sampleRate > 0) bpRates.add(fmt.sampleRate)
                if (fmt.encoding > 0) encodings.add(fmt.encoding)
                val ch = fmt.channelCount
                if (ch in 1..16 && ch > maxCh) maxCh = ch
            }
            BitPerfectHardwareCapabilities(
                bitPerfectRates = bpRates.sorted(),
                encodings = encodings.toList(),
                maxChannels = maxCh
            )
        } catch (_: Throwable) {
            BitPerfectHardwareCapabilities()
        }
    }

    private fun findBestAudioStreamingInterface(device: UsbDevice): UsbInterface? {
        val audioStreaming = collectDeviceInterfaces(device)
            .filter { it.interfaceClass == UsbConstants.USB_CLASS_AUDIO }
        return audioStreaming.firstOrNull { intf ->
            intf.interfaceSubclass == 2 && intf.endpointCount > 0
        } ?: audioStreaming.firstOrNull { it.interfaceSubclass == 2 }
            ?: audioStreaming.firstOrNull()
    }

    private fun isUsbHeadsetType(type: Int): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    private fun isUsbAudioDevice(info: AudioDeviceInfo): Boolean {
        return info.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            isUsbHeadsetType(info.type) ||
            info.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
    }

    private fun isAuxWiredDevice(info: AudioDeviceInfo): Boolean {
        return info.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            info.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            info.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
            info.type == AudioDeviceInfo.TYPE_LINE_DIGITAL ||
            info.type == AudioDeviceInfo.TYPE_AUX_LINE
    }

    private fun categorizeDevice(type: Int): OutputEndpointCategory {
        if (isUsbHeadsetType(type)) return OutputEndpointCategory.USB_DAC
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        ) {
            return OutputEndpointCategory.BLUETOOTH
        }
        return when (type) {
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> OutputEndpointCategory.USB_DAC

            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_AUX_LINE -> OutputEndpointCategory.AUX_WIRED

            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> OutputEndpointCategory.BLUETOOTH

            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> OutputEndpointCategory.SPEAKER

            else -> OutputEndpointCategory.OTHER
        }
    }

    private fun deviceTypeLabel(type: Int): String {
        if (isUsbHeadsetType(type)) return "USB-C DAC Headset"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET) {
            return "LE Audio Headset"
        }
        return when (type) {
            AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Audio DAC"
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB Accessory"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "3.5mm Aux Headphones"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "3.5mm Aux Headset"
            AudioDeviceInfo.TYPE_LINE_ANALOG -> "Analog Line-Out"
            AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Digital S/PDIF Out"
            AudioDeviceInfo.TYPE_AUX_LINE -> "Aux Line-Out"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Device Speaker"
            else -> "Audio Endpoint #$type"
        }
    }

    private fun encodingLabel(encoding: Int): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_DSD) {
            return "Native DSD"
        }
        return when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> "16-bit PCM"
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> "24-bit PCM"
            AudioFormat.ENCODING_PCM_32BIT -> "32-bit PCM"
            AudioFormat.ENCODING_PCM_FLOAT -> "32-bit Float"
            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun getParcelableUsbDevice(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }
}
