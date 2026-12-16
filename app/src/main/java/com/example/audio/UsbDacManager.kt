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
import com.example.data.model.HeadphoneTransport
import com.example.data.model.OutputEndpointCategory
import com.example.data.model.UsbDacHardwareInfo
import com.example.data.model.UsbInterfaceDescriptorInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
            val maxChannels: Int = 2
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

        fun parseRawUacDescriptorBytes(raw: ByteArray): UacCapabilityProbe {
            val rates = linkedSetOf<Int>()
            val bits = linkedSetOf<Int>()
            val clockIds = linkedSetOf<Int>()
            var maxChannels = 2

            var offset = 0
            while (offset + 1 < raw.size) {
                val len = raw[offset].toInt() and 0xFF
                if (len < 2 || offset + len > raw.size) break
                val descType = raw[offset + 1].toInt() and 0xFF
                if (descType == 0x24 && len >= 4) {
                    val subType = raw[offset + 2].toInt() and 0xFF
                    // UAC 2.0 Clock Source (0x0A) & Clock Selector (0x0B) entity descriptors
                    if ((subType == 0x0A || subType == 0x0B) && len >= 7) {
                        val clockId = raw[offset + 3].toInt() and 0xFF
                        if (clockId > 0) clockIds.add(clockId)
                    }
                    // AudioStreaming AS_GENERAL (0x01) for UAC2 channel count (bNrChannels at +10)
                    if (subType == 0x01 && len >= 16) {
                        val ch = raw[offset + 10].toInt() and 0xFF
                        if (ch in 1..16 && ch > maxChannels) maxChannels = ch
                    }
                    // AudioStreaming FORMAT_TYPE (0x02), FORMAT_TYPE_I (0x01)
                    if (subType == 0x02 && len >= 6) {
                        val formatType = raw[offset + 3].toInt() and 0xFF
                        if (formatType == 0x01) {
                            if (len >= 11) {
                                // UAC 1.0 FORMAT_TYPE_I
                                val ch = raw[offset + 4].toInt() and 0xFF
                                if (ch in 1..16 && ch > maxChannels) maxChannels = ch
                                val subFrameSize = raw[offset + 5].toInt() and 0xFF
                                val rawBitRes = raw[offset + 6].toInt() and 0xFF
                                val inferredBits = when {
                                    rawBitRes in listOf(16, 24, 32) -> rawBitRes
                                    subFrameSize in 2..4 -> subFrameSize * 8
                                    else -> 0
                                }
                                if (inferredBits > 0) bits.add(inferredBits)
                                val samFreqType = raw[offset + 7].toInt() and 0xFF
                                if (samFreqType == 0 && len >= 14) {
                                    val minRate = read24Le(raw, offset + 8)
                                    val maxRate = read24Le(raw, offset + 11)
                                    STANDARD_AUDIOPHILE_RATES
                                        .filter { it in minRate..maxRate }
                                        .forEach { rates.add(it) }
                                } else {
                                    var pos = offset + 8
                                    repeat(samFreqType) {
                                        if (pos + 2 < offset + len) {
                                            val r = read24Le(raw, pos)
                                            if (r in 8000..768000) rates.add(r)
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
                                if (inferredBits > 0) bits.add(inferredBits)
                            }
                        }
                    }
                }
                offset += len
            }

            return UacCapabilityProbe(
                sampleRates = rates.sorted(),
                bitResolutions = bits.sorted(),
                uac2ClockIds = clockIds.toList(),
                maxChannels = maxChannels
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
            refreshEndpointsAsync()
            val addedUsb = addedDevices?.any { isUsbAudioDevice(it) } == true
            if (addedUsb) {
                refreshUsbHardwareDevicesAsync()
                onManualScanRequestedCallback?.invoke()
            }
            addedDevices?.firstOrNull {
                isUsbAudioDevice(it) || isAuxWiredDevice(it) || isBluetoothHeadphoneDevice(it)
            }?.let { dev ->
                _lastEventLog.value = "Detected output: ${dev.productName} (${deviceTypeLabel(dev.type)})"
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            removedDevices?.forEach { removed ->
                probedRatesCache.remove(removed.id)
                if (removed.id == selectedDeviceId) {
                    selectedDeviceId = null
                }
                if (activeBitPerfectDevice?.id == removed.id) {
                    clearBitPerfectMixer()
                }
            }
            refreshEndpointsAsync()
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
                        refreshUsbHardwareDevicesAsync()
                        onUsbPermissionResultCallback?.invoke(device, verifiedGranted)
                    } else {
                        refreshUsbHardwareDevicesAsync()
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
        }
    }

    fun refreshAllSync() {
        refreshUsbHardwareDevicesSync()
        refreshEndpointsSync()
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
                val reportedRates = (info.sampleRates.filter { it > 0 } + profileRates).distinct().sorted()
                val bitPerfectRates = queryBitPerfectRates(info)
                val matchingUsbHw = matchUsbHardwareForAudioDevice(info, usbHardwareSnapshot)
                val uacRates = matchingUsbHw?.uacDetectedSampleRates.orEmpty()
                val uacEncodings = matchingUsbHw?.uacBitResolutions.orEmpty().map { "${it}-bit PCM" }
                val baseRates = if (reportedRates.isNotEmpty()) {
                    (reportedRates + bitPerfectRates)
                } else {
                    (probeSupportedSampleRates(info, bitPerfectRates) + bitPerfectRates)
                }
                val rates = (baseRates + uacRates).distinct().sorted()
                val encodings = (
                    info.encodings.toList().mapNotNull { encodingLabel(it) } +
                        profileEncodings.mapNotNull { encodingLabel(it) } +
                        uacEncodings
                    )
                    .distinct()
                    .ifEmpty { listOf("16-bit PCM", "32-bit Float") }
                val maxChannels = maxOf(
                    info.channelCounts.maxOrNull() ?: 2,
                    profileMaxChannels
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
                        "AudioTrack HAL Probe"
                }

                AudioOutputEndpoint(
                    deviceId = info.id,
                    productName = info.productName?.toString()?.takeIf { it.isNotBlank() }
                        ?: deviceTypeLabel(info.type),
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
                val rawProduct = routedInfo.productName?.toString()?.takeIf { it.isNotBlank() }
                    ?: deviceTypeLabel(routedInfo.type)
                classifyEndpoint(
                    typeCode = routedInfo.type,
                    productName = rawProduct,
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

    private fun refreshUsbHardwareDevicesSync() {
        synchronized(usbClaimLock) {
            val manager = usbManager ?: run {
                _usbHardwareDevices.value = emptyList()
                return
            }
        try {
            val list = manager.deviceList.values
                .filter { dev ->
                    dev.deviceClass == UsbConstants.USB_CLASS_AUDIO ||
                        (0 until dev.interfaceCount).any { idx ->
                            dev.getInterface(idx).interfaceClass == UsbConstants.USB_CLASS_AUDIO
                        }
                }
                .map { dev ->
                    val interfaces = (0 until dev.interfaceCount).map { i ->
                        val intf = dev.getInterface(i)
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
                        UacCapabilityProbe(emptyList(), emptyList())
                    }

                    val claimedIntfId = claimedExclusiveInterfaces[dev.deviceName]
                    UsbDacHardwareInfo(
                        deviceKey = dev.deviceName,
                        usbDeviceId = dev.deviceId,
                        productName = dev.productName ?: "USB Audio DAC",
                        manufacturerName = dev.manufacturerName ?: "USB Audio Class",
                        vendorIdHex = String.format(Locale.US, "0x%04X", dev.vendorId),
                        productIdHex = String.format(Locale.US, "0x%04X", dev.productId),
                        deviceClass = dev.deviceClass,
                        uacVersionLabel = uacVer,
                        hasPermission = hasPerm,
                        isExclusiveClaimed = claimedIntfId != null,
                        claimedInterfaceId = claimedIntfId,
                        uacDetectedSampleRates = uacParsed.sampleRates,
                        uacBitResolutions = uacParsed.bitResolutions,
                        interfaces = interfaces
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
                if (profile.format > 0) encodings.add(profile.format)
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

    private fun parseUacDescriptors(manager: UsbManager, device: UsbDevice): UacCapabilityProbe {
        val rates = linkedSetOf<Int>()
        val bits = linkedSetOf<Int>()
        var maxChannels = 2
        val acInterfaceId = (0 until device.interfaceCount)
            .map { device.getInterface(it) }
            .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_AUDIO && it.interfaceSubclass == 1 }
            ?.id ?: 0

        val conn = try {
            manager.openDevice(device)
        } catch (_: Throwable) {
            null
        }
        try {
            val raw = conn?.rawDescriptors ?: return UacCapabilityProbe(emptyList(), emptyList())
            val parsedRaw = parseRawUacDescriptorBytes(raw)
            rates.addAll(parsedRaw.sampleRates)
            bits.addAll(parsedRaw.bitResolutions)
            maxChannels = parsedRaw.maxChannels

            // Query UAC 2.0 hardware clock ranges via USB Host controlTransfer (GET_RANGE -> GET_CUR fallback)
            if (parsedRaw.uac2ClockIds.isNotEmpty()) {
                val rangeBuf = ByteArray(128)
                val curBuf = ByteArray(4)
                for (clockId in parsedRaw.uac2ClockIds) {
                    val wIndex = (clockId shl 8) or (acInterfaceId and 0xFF)
                    var gotClockRates = false
                    val transferred = try {
                        conn.controlTransfer(
                            /* requestType = */ 0xA1, // Device-to-Host | Class | Interface
                            /* request = */ 0x02,     // UAC2 RANGE
                            /* value = */ 0x0100,     // CS_SAM_FREQ_CONTROL (0x01) << 8
                            /* index = */ wIndex,
                            rangeBuf,
                            rangeBuf.size,
                            300
                        )
                    } catch (_: Throwable) {
                        -1
                    }
                    if (transferred >= 14) {
                        val numSubRanges = (rangeBuf[0].toInt() and 0xFF) or
                            ((rangeBuf[1].toInt() and 0xFF) shl 8)
                        var pos = 2
                        repeat(numSubRanges.coerceAtMost(10)) {
                            if (pos + 11 < transferred) {
                                val minHz = read32Le(rangeBuf, pos)
                                val maxHz = read32Le(rangeBuf, pos + 4)
                                val resHz = read32Le(rangeBuf, pos + 8)
                                if (minHz in 8000..768000 && maxHz in minHz..768000) {
                                    gotClockRates = true
                                    if (minHz == maxHz || resHz == 0) {
                                        rates.add(minHz)
                                    } else {
                                        STANDARD_AUDIOPHILE_RATES
                                            .filter { it in minHz..maxHz }
                                            .forEach { rates.add(it) }
                                    }
                                }
                            }
                            pos += 12
                        }
                    }
                    if (!gotClockRates) {
                        val curLen = try {
                            conn.controlTransfer(
                                /* requestType = */ 0xA1,
                                /* request = */ 0x01,     // UAC2 CUR
                                /* value = */ 0x0100,     // CS_SAM_FREQ_CONTROL
                                /* index = */ wIndex,
                                curBuf,
                                curBuf.size,
                                250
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
            maxChannels = maxChannels
        )
    }

    fun requestUsbPermission(deviceKey: String) {
        try {
            val manager = usbManager ?: return
            val device = manager.deviceList[deviceKey] ?: return
            if (manager.hasPermission(device)) {
                _lastEventLog.value = "USB permission already granted for ${device.productName ?: deviceKey}"
                refreshUsbHardwareDevicesAsync()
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

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun pickBestBitPerfectAttributes(
        candidates: List<AudioMixerAttributes>,
        targetSampleRateHz: Int,
        desiredEncoding: Int?
    ): AudioMixerAttributes {
        if (targetSampleRateHz > 0 && desiredEncoding != null) {
            candidates.firstOrNull {
                it.format.sampleRate == targetSampleRateHz && it.format.encoding == desiredEncoding
            }?.let { return it }
        }
        if (targetSampleRateHz > 0) {
            // Prefer integer PCM formats matching ExoPlayer DefaultAudioSink PCM output
            candidates.firstOrNull {
                it.format.sampleRate == targetSampleRateHz &&
                    it.format.encoding != AudioFormat.ENCODING_PCM_FLOAT
            }?.let { return it }
            candidates.firstOrNull { it.format.sampleRate == targetSampleRateHz }?.let { return it }

            // Integer multiple of the clock family (e.g. 44.1k->88.2k/176.4k or 48k->96k/192k)
            val is441Family = targetSampleRateHz % 44100 == 0
            val familyCandidates = candidates.filter {
                if (is441Family) it.format.sampleRate % 44100 == 0 else it.format.sampleRate % 48000 == 0
            }
            familyCandidates
                .filter { it.format.sampleRate >= targetSampleRateHz }
                .minByOrNull { it.format.sampleRate }
                ?.let { return it }
            familyCandidates.maxByOrNull { it.format.sampleRate }?.let { return it }
        }
        if (desiredEncoding != null) {
            candidates.firstOrNull { it.format.encoding == desiredEncoding }?.let { return it }
        }
        return candidates.firstOrNull { it.format.sampleRate == 48000 || it.format.sampleRate == 44100 }
            ?: candidates.first()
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
                activeEp?.supportedSampleRates.orEmpty() +
                uacRates
            ).distinct()
        val bitPerfectRates = device?.let { queryBitPerfectRates(it) }.orEmpty()
        if (deviceRates.contains(desired) || bitPerfectRates.contains(desired)) {
            return desired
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
            if (deviceRates.contains(rate) || bitPerfectRates.contains(rate)) {
                return rate
            }
            if (isSafeAudioTrackProbeRate(rate) && canOpenAudioTrack(rate, AudioFormat.ENCODING_PCM_16BIT)) {
                return rate
            }
        }
        return 48000
    }

    fun canOpenAudioTrack(sampleRateHz: Int, encoding: Int): Boolean {
        if (!isSafeAudioTrackProbeRate(sampleRateHz)) {
            if (sampleRateHz !in 8000..384000) return false
            val dev = runCatching { getSelectedAudioDeviceInfo() }.getOrNull() ?: return false
            val (profileRates, profileEncodings, _) = extractAudioProfileCapabilities(dev)
            val uacRates = matchUsbHardwareForAudioDevice(dev, _usbHardwareDevices.value)?.uacDetectedSampleRates.orEmpty()
            val rateSupported = dev.sampleRates.contains(sampleRateHz) ||
                profileRates.contains(sampleRateHz) ||
                uacRates.contains(sampleRateHz) ||
                queryBitPerfectRates(dev).contains(sampleRateHz)
            if (!rateSupported) return false
            val encodings = (dev.encodings.toList() + profileEncodings).distinct()
            return encodings.isEmpty() || encodings.contains(encoding)
        }
        return try {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRateHz,
                AudioFormat.CHANNEL_OUT_STEREO,
                encoding
            )
            minBuf > 0
        } catch (_: Throwable) {
            false
        }
    }

    private fun probeSupportedSampleRates(
        info: AudioDeviceInfo,
        precomputedBitPerfectRates: List<Int>? = null
    ): List<Int> {
        val bpRates = precomputedBitPerfectRates ?: queryBitPerfectRates(info)
        val (profileRates, _, _) = extractAudioProfileCapabilities(info)
        val reported = (info.sampleRates.filter { it > 0 } + profileRates + bpRates).distinct().sorted()
        if (reported.isNotEmpty()) return reported
        return probedRatesCache.getOrPut(info.id) {
            STANDARD_AUDIOPHILE_RATES
                .filter { rate -> isSafeAudioTrackProbeRate(rate) }
                .filter { rate -> canOpenAudioTrack(rate, AudioFormat.ENCODING_PCM_16BIT) }
                .ifEmpty { listOf(44100, 48000) }
        }
    }

    private fun queryBitPerfectRates(info: AudioDeviceInfo): List<Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return emptyList()
        if (!isUsbAudioDevice(info)) return emptyList()
        val manager = audioManager ?: return emptyList()
        return try {
            manager.getSupportedMixerAttributes(info)
                .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
                .map { it.format.sampleRate }
                .distinct()
                .sorted()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun findBestAudioStreamingInterface(device: UsbDevice): UsbInterface? {
        val audioStreaming = (0 until device.interfaceCount)
            .map { device.getInterface(it) }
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
