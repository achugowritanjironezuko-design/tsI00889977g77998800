package com.example.data.model

import androidx.compose.runtime.Immutable

enum class TargetSampleRate(val hz: Int, val label: String, val badge: String) {
    AUTO(0, "Auto (Match Source)", "NATIVE"),
    SR_44100(44100, "44.1 kHz", "44.1k"),
    SR_48000(48000, "48 kHz", "48k"),
    SR_88200(88200, "88.2 kHz", "88.2k"),
    SR_96000(96000, "96 kHz", "96k"),
    SR_176400(176400, "176.4 kHz", "176.4k"),
    SR_192000(192000, "192 kHz", "192k"),
    SR_352800(352800, "352.8 kHz (DXD)", "352.8k"),
    SR_384000(384000, "384 kHz (Ultra)", "384k");

    companion object {
        fun fromHz(hz: Int): TargetSampleRate =
            entries.firstOrNull { it.hz == hz } ?: AUTO
    }
}

enum class TargetBitDepth(val bits: Int, val label: String) {
    AUTO(0, "Auto (Source Native)"),
    PCM_16(16, "16-bit PCM"),
    PCM_24(24, "24-bit Packed PCM"),
    PCM_32(32, "32-bit PCM"),
    PCM_FLOAT(33, "32-bit Float (Hi-Fi Aux)");

    companion object {
        fun fromBits(bits: Int): TargetBitDepth =
            entries.firstOrNull { it.bits == bits } ?: AUTO
    }
}

enum class UsbBufferPreset(val ms: Int, val label: String) {
    LOW_LATENCY(16, "Low Latency (16 ms)"),
    BALANCED(40, "Balanced (40 ms)"),
    AUDIOPHILE(100, "Audiophile (100 ms)"),
    MAXIMUM(200, "Max Stability (200 ms)");

    companion object {
        fun fromMs(ms: Int): UsbBufferPreset =
            entries.firstOrNull { it.ms == ms } ?: AUDIOPHILE
    }
}

enum class OutputEndpointCategory(val label: String) {
    USB_DAC("USB DAC"),
    AUX_WIRED("3.5mm Aux / Line-Out"),
    BLUETOOTH("Bluetooth"),
    SPEAKER("Internal Speaker"),
    OTHER("Digital / Other")
}

@Immutable
data class AudioOutputEndpoint(
    val deviceId: Int,
    val productName: String,
    val category: OutputEndpointCategory,
    val typeCode: Int,
    val typeLabel: String,
    val supportedSampleRates: List<Int>,
    val maxSupportedSampleRateHz: Int,
    val supportedEncodings: List<String>,
    val maxChannels: Int,
    val supportsBitPerfectMixer: Boolean,
    val bitPerfectMixerRates: List<Int>,
    val detectionSource: String,
    val isSelected: Boolean = false
)

@Immutable
data class UsbInterfaceDescriptorInfo(
    val interfaceId: Int,
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int,
    val alternateSetting: Int,
    val endpointCount: Int,
    val hasIsochronousOut: Boolean,
    val maxPacketSizeBytes: Int,
    val classLabel: String
)

@Immutable
data class UsbDacHardwareInfo(
    val deviceKey: String,
    val usbDeviceId: Int,
    val productName: String,
    val manufacturerName: String,
    val vendorIdHex: String,
    val productIdHex: String,
    val deviceClass: Int,
    val uacVersionLabel: String,
    val hasPermission: Boolean,
    val isExclusiveClaimed: Boolean,
    val claimedInterfaceId: Int?,
    val uacDetectedSampleRates: List<Int>,
    val uacBitResolutions: List<Int>,
    val interfaces: List<UsbInterfaceDescriptorInfo>
)

enum class MediaVisualQuality(
    val heightPx: Int,
    val maxWidthPx: Int,
    val artSizePx: Int,
    val label: String,
    val badge: String
) {
    HD_720P(720, 1280, 720, "720p HD (Ultra Fast)", "720p"),
    FULL_HD_1080P(1080, 1920, 1080, "1080p Full HD (Crisp)", "1080p");

    companion object {
        fun fromHeightPx(heightPx: Int): MediaVisualQuality =
            entries.firstOrNull { it.heightPx == heightPx } ?: FULL_HD_1080P
    }
}

enum class UiDesignStyle(val key: String, val label: String, val subtitle: String) {
    ONE_UI_9("one_ui_9", "One UI 9", "Now Bar, Comfort Viewing Header & Squircle Glass"),
    IOS_27("ios_27", "iOS 27 Liquid Glass", "Refractive specular glass, Dynamic Island & Control Center"),
    COLOR_OS("color_os", "ColorOS 16", "Fluid Cloud, Trinity Engine, Mist Glass & Pebble UI"),
    OXYGEN_OS_17("oxygen_os_17", "OxygenOS 16", "Live Alerts, Parallel Processing, HyperBoost & Flux UI"),
    STUDIO_OBSIDIAN("studio_obsidian", "Studio Reference", "Classic obsidian & amber pro mastering deck");

    companion object {
        fun fromKey(key: String?): UiDesignStyle =
            entries.firstOrNull { it.key == key } ?: ONE_UI_9
    }
}

enum class UiAccentColor(val key: String, val label: String) {
    SAPPHIRE_BLUE("sapphire_blue", "One UI Blue"),
    LIQUID_CYAN("liquid_cyan", "Liquid Cyan"),
    AQUAMORPHIC_TEAL("aquamorphic_teal", "Aquamorphic Teal"),
    NEVER_SETTLE_RED("never_settle_red", "Oxygen Crimson"),
    AMBER_STUDIO("amber_studio", "Studio Amber"),
    AURORA_VIOLET("aurora_violet", "Aurora Violet"),
    EMERALD_SIGNAL("emerald_signal", "Emerald Mint");

    companion object {
        fun fromKey(key: String?): UiAccentColor =
            entries.firstOrNull { it.key == key } ?: SAPPHIRE_BLUE
    }
}

enum class UiIconStyle(val key: String, val label: String) {
    ONE_UI_SQUIRCLE("one_ui_squircle", "One UI 9 Squircle"),
    IOS_LIQUID_CAPSULE("ios_liquid_capsule", "iOS 27 Liquid Orb"),
    AQUAMORPHIC_PEBBLE("aquamorphic_pebble", "ColorOS 16 Pebble"),
    ADAPTIVE("adaptive", "Oxygen 16 Crisp");

    companion object {
        fun fromKey(key: String?): UiIconStyle =
            entries.firstOrNull { it.key == key } ?: ONE_UI_SQUIRCLE
    }
}

enum class AnimationProfile(val key: String, val label: String, val subtitle: String) {
    FLUID_120HZ("fluid_120hz", "Fluid 120 Hz", "Silky low-latency One UI 9 spring transitions"),
    SPRING_BOUNCE("spring_bounce", "iOS 27 Spring", "Elastic tactile bounce & luminous motion"),
    OXYGEN_HYPER_SNAP("oxygen_hyper_snap", "Parallel 16/17", "OxygenOS 16 & ColorOS 16 Parallel Processing snap"),
    TURBO_ZERO("turbo_zero", "9x Turbo Cool", "Zero-lag snap frames, thermal guard & 120 Hz lock");

    companion object {
        fun fromKey(key: String?): AnimationProfile =
            entries.firstOrNull { it.key == key } ?: FLUID_120HZ
    }
}

@Immutable
data class DacSettings(
    val exclusiveUsbMode: Boolean = true,
    val allAppsUsbBridgeEnabled: Boolean = true,
    val backgroundServiceEnabled: Boolean = true,
    val bitPerfectMode: Boolean = false,
    val auxHighQualityMode: Boolean = true,
    val bypassDspInBitPerfect: Boolean = true,
    val targetSampleRate: TargetSampleRate = TargetSampleRate.AUTO,
    val targetBitDepth: TargetBitDepth = TargetBitDepth.AUTO,
    val usbBufferPreset: UsbBufferPreset = UsbBufferPreset.AUDIOPHILE,
    val dsdOverPcmEnabled: Boolean = true,
    val gaplessPlayback: Boolean = true,
    val preferredOutputDeviceId: Int? = null,
    val mediaVisualQuality: MediaVisualQuality = MediaVisualQuality.FULL_HD_1080P,
    val darkTheme: Boolean = true,
    val dynamicColor: Boolean = false,
    val uiDesignStyle: UiDesignStyle = UiDesignStyle.ONE_UI_9,
    val uiAccentColor: UiAccentColor = UiAccentColor.SAPPHIRE_BLUE,
    val uiIconStyle: UiIconStyle = UiIconStyle.ONE_UI_SQUIRCLE,
    val animationProfile: AnimationProfile = AnimationProfile.FLUID_120HZ,
    val dynamicPillEnabled: Boolean = true,
    val liquidGlassEffectsEnabled: Boolean = true,
    val oneUiViewingHeaderEnabled: Boolean = true,
    val performanceTurboEnabled: Boolean = true
)

@Immutable
data class SignalPathState(
    val sourceFormat: String = "IDLE",
    val sourceSampleRateHz: Int = 0,
    val sourceBitDepth: Int = 0,
    val decoderName: String = "Media3 Lossless",
    val dspStageLabel: String = "RootlessJamesDSP System Bridge",
    val isDspBypassed: Boolean = false,
    val activeTransport: String = "Android Audio HAL",
    val isBitPerfectActive: Boolean = false,
    val isExclusiveUsbClaimed: Boolean = false,
    val outputDeviceName: String = "System Output",
    val outputCategory: OutputEndpointCategory = OutputEndpointCategory.SPEAKER,
    val negotiatedSampleRateHz: Int = 48000,
    val negotiatedBitDepthLabel: String = "32-bit Float"
)

enum class TestToneType(val label: String, val subtitle: String) {
    SINE_1KHZ("1 kHz Reference", "Pure -6 dBFS sine wave"),
    SINE_440HZ("440 Hz A4 Pitch", "Studio concert tuning tone"),
    LOG_SWEEP("20 Hz – 20 kHz Sweep", "Full-range DAC linearity sweep"),
    LR_POLARITY("L / R Channel Check", "Alternating Left & Right pulse"),
    DITHER_NOISE("TPDF Noise Floor", "Low-level -60 dBFS dither test")
}

@Immutable
data class SignalLabState(
    val isPlaying: Boolean = false,
    val selectedTone: TestToneType = TestToneType.SINE_1KHZ,
    val sampleRateHz: Int = 96000,
    val bitDepthBits: Int = 24,
    val actualTrackSampleRateHz: Int = 0,
    val actualEncodingLabel: String = "",
    val bufferSizeFrames: Int = 0,
    val underrunCount: Int = 0,
    val statusMessage: String = "Ready to probe output hardware"
)

enum class HeadphoneTransport(val label: String) {
    NONE_OR_SPEAKER("Speaker / Non-Headphone"),
    WIRED_35MM("3.5mm Wired Headphones"),
    USB_HEADSET_DAC("USB-C DAC / Headset"),
    BLUETOOTH_HEADSET("Bluetooth Headset / IEM")
}

@Immutable
data class ActiveOutputRoute(
    val isHeadphone: Boolean = false,
    val transport: HeadphoneTransport = HeadphoneTransport.NONE_OR_SPEAKER,
    val detectedDeviceName: String = "Device Speaker",
    val typeLabel: String = "Internal Speaker",
    val deviceId: Int? = null,
    val blockReason: String = "Speaker output active"
)

@Immutable
data class RootlessJamesDspState(
    val packageName: String = "me.timschneeberger.rootlessjamesdsp",
    val isInstalled: Boolean = false,
    val versionName: String? = null,
    val activeAudioSessionId: Int = 0,
    val playbackCaptureAllowed: Boolean = true,
    val sessionBroadcastSent: Boolean = false,
    val statusSummary: String = "Checking RootlessJamesDSP extension..."
)

@Immutable
data class MusicExtensionAppInfo(
    val packageName: String,
    val appName: String,
    val isInstalled: Boolean,
    val roleLabel: String,
    val isPriorityPartner: Boolean,
    val usbRoutingNote: String
)

@Immutable
data class ActiveAudioSessionInfo(
    val usageLabel: String,
    val contentTypeLabel: String,
    val clientUid: Int,
    val isActive: Boolean,
    val summary: String
)
