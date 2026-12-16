package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.UsbDacManager
import com.example.data.model.AudioOutputEndpoint
import com.example.data.model.DacSettings
import com.example.data.model.HalSystemDiagnostics
import com.example.data.model.OutputEndpointCategory
import com.example.data.model.SignalLabState
import com.example.data.model.TargetBitDepth
import com.example.data.model.TargetSampleRate
import com.example.data.model.TestToneType
import com.example.data.model.UiDesignStyle
import com.example.data.model.UsbBufferPreset
import com.example.data.model.UsbDacHardwareInfo
import com.example.data.model.UsbHardwareVolumeState
import com.example.ui.Lock120HzScrollEffect
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AppIcons
import com.example.ui.theme.LocalUiCustomization
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.OsCardSurface
import com.example.ui.theme.OsScreenHeader
import com.example.ui.theme.PrecisionCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.StudioViolet
import com.example.ui.theme.contrastOnColor
import com.example.ui.theme.meldFilterChipColors
import com.example.ui.theme.meldOutlinedButtonColors
import java.util.Locale
import kotlin.math.roundToInt

private val ALL_KHZ_TIERS = listOf(44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000)
private val LAB_SAMPLE_RATES = listOf(44100, 48000, 96000, 192000, 384000)
private val LAB_BIT_DEPTHS = listOf(16 to "16-bit", 24 to "24-bit", 32 to "32-bit", 33 to "Float")
private val HeroOverlayGradient = Brush.verticalGradient(
    colors = listOf(
        ObsidianBg.copy(alpha = 0.25f),
        ObsidianBg.copy(alpha = 0.92f)
    )
)

@Composable
fun UsbDacScreen(
    endpoints: List<AudioOutputEndpoint>,
    usbDevices: List<UsbDacHardwareInfo>,
    dacSettings: DacSettings,
    bitPerfectStatus: String,
    usbEventLog: String,
    usbDetectionStatus: UsbDacManager.UsbDetectionServiceStatus,
    signalLabState: SignalLabState,
    usbHardwareVolume: UsbHardwareVolumeState = UsbHardwareVolumeState(),
    halDiagnostics: HalSystemDiagnostics = HalSystemDiagnostics(),
    canOpenSystemEffects: Boolean = false,
    canOpenSystemSoundSettings: Boolean = false,
    canOpenDeveloperUsbSettings: Boolean = false,
    onRefreshHardware: () -> Unit,
    onSelectEndpoint: (Int) -> Unit,
    onRequestUsbPermission: (String) -> Unit,
    onToggleExclusiveClaim: (UsbDacHardwareInfo) -> Unit,
    onSetBitPerfect: (Boolean) -> Unit,
    onSetAllAppsUsbBridge: (Boolean) -> Unit = {},
    onSetAuxHighQuality: (Boolean) -> Unit,
    onSetBypassDspInBitPerfect: (Boolean) -> Unit = {},
    onSetDsdOverPcm: (Boolean) -> Unit = {},
    onSetGapless: (Boolean) -> Unit = {},
    onSetUsbBuffer: (UsbBufferPreset) -> Unit = {},
    onSetAutoRequestUsbPermission: (Boolean) -> Unit = {},
    onSetSyncSystemVolumeWithDac: (Boolean) -> Unit = {},
    onSetPauseOnUsbDetach: (Boolean) -> Unit = {},
    onSetDuckOnAudioFocus: (Boolean) -> Unit = {},
    onSetUsbHardwareVolumePercent: (Int) -> Unit = {},
    onSetUsbHardwareMuted: (Boolean) -> Unit = {},
    onSetTargetSampleRate: (TargetSampleRate) -> Unit,
    onSetTargetBitDepth: (TargetBitDepth) -> Unit,
    onSelectLabTone: (TestToneType) -> Unit,
    onSelectLabSampleRate: (Int) -> Unit,
    onSelectLabBitDepth: (Int) -> Unit,
    onToggleLabPlayback: () -> Unit,
    onSetBackgroundService: (Boolean) -> Unit = {},
    onOpenSystemEffects: () -> Unit = {},
    onOpenSystemSoundSettings: () -> Unit = {},
    onOpenDeveloperUsbSettings: () -> Unit = {},
    onOpenMediaFile: () -> Unit = {},
    onSelectDesignStyle: (UiDesignStyle) -> Unit = {},
    bottomPadding: Dp
) {
    val activeEndpoint = remember(endpoints) {
        endpoints.firstOrNull { it.isSelected } ?: endpoints.firstOrNull()
    }
    val supportedSampleRateSet = remember(activeEndpoint) {
        activeEndpoint?.supportedSampleRates?.toSet().orEmpty()
    }
    val anyExclusiveClaimed = remember(usbDevices) {
        usbDevices.any { it.isExclusiveClaimed }
    }
    val contentPadding = remember(bottomPadding) {
        PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding + 16.dp)
    }

    // Read only exact setting fields needed per item so each item skips unrelated setting updates
    val oneUiHeaderEnabled = dacSettings.oneUiViewingHeaderEnabled
    val uiDesignStyle = dacSettings.uiDesignStyle
    val bitPerfectMode = dacSettings.bitPerfectMode
    val allAppsUsbBridgeEnabled = dacSettings.allAppsUsbBridgeEnabled
    val auxHighQualityMode = dacSettings.auxHighQualityMode
    val backgroundServiceEnabled = dacSettings.backgroundServiceEnabled
    val bypassDspInBitPerfect = dacSettings.bypassDspInBitPerfect
    val dsdOverPcmEnabled = dacSettings.dsdOverPcmEnabled
    val gaplessPlayback = dacSettings.gaplessPlayback
    val usbBufferPreset = dacSettings.usbBufferPreset
    val autoRequestUsbPermission = dacSettings.autoRequestUsbPermission
    val syncSystemVolumeWithDac = dacSettings.syncSystemVolumeWithDac
    val pauseOnUsbDetach = dacSettings.pauseOnUsbDetach
    val duckOnAudioFocus = dacSettings.duckOnAudioFocus
    val targetSampleRate = dacSettings.targetSampleRate
    val targetBitDepth = dacSettings.targetBitDepth

    val listState = rememberLazyListState()
    Lock120HzScrollEffect(listState)
    LazyColumn(
        state = listState,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "usb_viewing_header", contentType = "header") {
            UsbViewingHeaderItem(
                activeStyle = uiDesignStyle,
                oneUiViewingHeaderEnabled = oneUiHeaderEnabled,
                onSelectStyle = onSelectDesignStyle
            )
        }

        item(key = "hero_banner", contentType = "hero") {
            UsbHeroBanner(
                activeEndpoint = activeEndpoint,
                anyExclusiveClaimed = anyExclusiveClaimed,
                bitPerfectMode = bitPerfectMode,
                bitPerfectStatus = bitPerfectStatus,
                usbEventLog = usbEventLog,
                onOpenMediaFile = onOpenMediaFile,
                onRefreshHardware = onRefreshHardware
            )
        }

        if (activeEndpoint != null) {
            item(key = "dac_matrix", contentType = "matrix") {
                val hasUnpermittedUsb = remember(usbDevices) { usbDevices.any { !it.hasPermission } }
                DacCapabilityMatrixCard(
                    endpoint = activeEndpoint,
                    hasUnpermittedUsbDac = hasUnpermittedUsb,
                    onProbeAgain = onRefreshHardware
                )
            }
        }

        item(key = "endpoints_header", contentType = "section_header") {
            Text(
                text = "ACTIVE OUTPUT ENDPOINTS (${endpoints.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        items(endpoints, key = { it.deviceId }, contentType = { "endpoint" }) { ep ->
            val onSelect = remember(ep.deviceId, onSelectEndpoint) { { onSelectEndpoint(ep.deviceId) } }
            EndpointCard(
                endpoint = ep,
                onSelect = onSelect
            )
        }

        item(key = "usb_driver_header", contentType = "section_header") {
            UsbDriverHeader(usbDetectionStatus = usbDetectionStatus)
        }

        if (usbDevices.isEmpty()) {
            item(key = "usb_empty_card", contentType = "empty_usb") {
                UsbEmptyHardwareCard()
            }
        } else {
            items(usbDevices, key = { it.deviceKey }, contentType = { "usb_hw" }) { dev ->
                val onRequestPermission = remember(dev.deviceKey, onRequestUsbPermission) {
                    { onRequestUsbPermission(dev.deviceKey) }
                }
                val onToggleClaim = remember(dev, onToggleExclusiveClaim) {
                    { onToggleExclusiveClaim(dev) }
                }
                UsbHostHardwareCard(
                    device = dev,
                    onRequestPermission = onRequestPermission,
                    onToggleExclusiveClaim = onToggleClaim
                )
            }
        }

        item(key = "usb_hardware_volume_card", contentType = "usb_volume") {
            UsbHardwareVolumeCard(
                volumeState = usbHardwareVolume,
                syncSystemVolumeWithDac = syncSystemVolumeWithDac,
                onVolumeChangePercent = onSetUsbHardwareVolumePercent,
                onToggleMute = onSetUsbHardwareMuted,
                onToggleSyncSystemVolume = onSetSyncSystemVolumeWithDac
            )
        }

        item(key = "sample_rate_header", contentType = "section_header") {
            Text(
                text = "COMPLETE USB HOST, HAL & AUDIO SETTINGS",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        item(key = "sample_rate_card", contentType = "settings_group") {
            SampleRateEngineCard(
                bitPerfectMode = bitPerfectMode,
                allAppsUsbBridgeEnabled = allAppsUsbBridgeEnabled,
                autoRequestUsbPermission = autoRequestUsbPermission,
                auxHighQualityMode = auxHighQualityMode,
                backgroundServiceEnabled = backgroundServiceEnabled,
                bypassDspInBitPerfect = bypassDspInBitPerfect,
                dsdOverPcmEnabled = dsdOverPcmEnabled,
                gaplessPlayback = gaplessPlayback,
                pauseOnUsbDetach = pauseOnUsbDetach,
                duckOnAudioFocus = duckOnAudioFocus,
                usbBufferPreset = usbBufferPreset,
                targetSampleRate = targetSampleRate,
                targetBitDepth = targetBitDepth,
                supportedSampleRateSet = supportedSampleRateSet,
                onSetBitPerfect = onSetBitPerfect,
                onSetAllAppsUsbBridge = onSetAllAppsUsbBridge,
                onSetAutoRequestUsbPermission = onSetAutoRequestUsbPermission,
                onSetAuxHighQuality = onSetAuxHighQuality,
                onSetBackgroundService = onSetBackgroundService,
                onSetBypassDspInBitPerfect = onSetBypassDspInBitPerfect,
                onSetDsdOverPcm = onSetDsdOverPcm,
                onSetGapless = onSetGapless,
                onSetPauseOnUsbDetach = onSetPauseOnUsbDetach,
                onSetDuckOnAudioFocus = onSetDuckOnAudioFocus,
                onSetUsbBuffer = onSetUsbBuffer,
                onSetTargetSampleRate = onSetTargetSampleRate,
                onSetTargetBitDepth = onSetTargetBitDepth
            )
        }

        item(key = "hal_diagnostics_card", contentType = "hal_diag") {
            HalSystemDiagnosticsCard(
                diagnostics = halDiagnostics,
                canOpenSystemSoundSettings = canOpenSystemSoundSettings,
                canOpenDeveloperUsbSettings = canOpenDeveloperUsbSettings,
                canOpenSystemEffects = canOpenSystemEffects,
                onRefreshHardware = onRefreshHardware,
                onOpenSystemSoundSettings = onOpenSystemSoundSettings,
                onOpenDeveloperUsbSettings = onOpenDeveloperUsbSettings,
                onOpenSystemEffects = onOpenSystemEffects
            )
        }

        item(key = "signal_lab_header", contentType = "section_header") {
            Text(
                text = "REFERENCE SIGNAL LAB (LIVE AUDIOTRACK)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        item(key = "signal_lab_card", contentType = "signal_lab") {
            SignalLabCard(
                state = signalLabState,
                onSelectTone = onSelectLabTone,
                onSelectRate = onSelectLabSampleRate,
                onSelectBitDepth = onSelectLabBitDepth,
                onTogglePlay = onToggleLabPlayback
            )
        }
    }
}

@Composable
private fun UsbViewingHeaderItem(
    activeStyle: UiDesignStyle,
    oneUiViewingHeaderEnabled: Boolean,
    onSelectStyle: (UiDesignStyle) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OsScreenHeader(
            title = "USB Audio Control",
            subtitle = "Direct USB-C DAC host, hardware descriptor probe & live signal lab",
            oneUiViewingHeaderEnabled = oneUiViewingHeaderEnabled
        )
        EnvironmentModeQuickBar(
            activeStyle = activeStyle,
            onSelectStyle = onSelectStyle
        )
    }
}

@Composable
private fun UsbHeroBanner(
    activeEndpoint: AudioOutputEndpoint?,
    anyExclusiveClaimed: Boolean,
    bitPerfectMode: Boolean,
    bitPerfectStatus: String,
    usbEventLog: String,
    onOpenMediaFile: () -> Unit,
    onRefreshHardware: () -> Unit
) {
    val ui = LocalUiCustomization.current
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val heroBorder = remember(
        ui.designStyle,
        ui.liquidGlassEffectsEnabled,
        ui.isLiquidGlass,
        ui.primaryAccent,
        outlineVariant
    ) {
        if (ui.designStyle == UiDesignStyle.IOS_27 && ui.liquidGlassEffectsEnabled) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.72f),
                    ui.primaryAccent.copy(alpha = 0.45f),
                    Color.White.copy(alpha = 0.22f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    if (ui.isLiquidGlass) Color.White.copy(alpha = 0.35f) else ui.primaryAccent.copy(alpha = 0.35f),
                    outlineVariant
                )
            )
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(ui.cardShape)
            .border(
                width = if (ui.designStyle == UiDesignStyle.IOS_27 && ui.liquidGlassEffectsEnabled) 1.25.dp else 1.dp,
                brush = heroBorder,
                shape = ui.cardShape
            )
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_dac_hero_banner_1795803129595),
            contentDescription = "USB DAC Hardware Amplifier",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(HeroOverlayGradient)
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = onOpenMediaFile,
                shape = CircleShape,
                color = ObsidianBg.copy(alpha = 0.72f),
                contentColor = Color.White,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .border(1.dp, PrecisionCyan.copy(alpha = 0.55f), CircleShape)
                    .testTag("open_media_file_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        AppIcons.FolderOpen,
                        contentDescription = "Play file from storage",
                        tint = PrecisionCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        "Play File",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            IconButton(
                onClick = onRefreshHardware,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(ObsidianBg.copy(alpha = 0.65f))
                    .testTag("refresh_dac_button")
            ) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "Probe DAC capabilities",
                    tint = Color.White
                )
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpecBadgePill(
                    text = if (anyExclusiveClaimed) {
                        "USB EXCLUSIVE LOCKED"
                    } else if (bitPerfectMode) {
                        bitPerfectStatus.uppercase()
                    } else {
                        activeEndpoint?.category?.label?.uppercase() ?: "AUDIO HAL"
                    },
                    accentColor = PrecisionCyan
                )
                if (activeEndpoint != null) {
                    SpecBadgePill(
                        text = "MAX ${formatKhz(activeEndpoint.maxSupportedSampleRateHz).uppercase()}",
                        accentColor = SignalGreen
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = activeEndpoint?.productName ?: "USB DAC & Aux Output Engine",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White
            )
            Text(
                text = usbEventLog,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.78f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun UsbDriverHeader(
    usbDetectionStatus: UsbDacManager.UsbDetectionServiceStatus
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "USB HOST EXCLUSIVE DRIVER",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            SpecBadgePill(
                text = when {
                    usbDetectionStatus.isForegroundActive -> "BACKGROUND ACTIVE"
                    usbDetectionStatus.isServiceActive -> "IN-APP MONITOR"
                    else -> "STANDBY"
                },
                accentColor = when {
                    usbDetectionStatus.isForegroundActive -> SignalGreen
                    usbDetectionStatus.isServiceActive -> PrecisionCyan
                    else -> AmberGold
                }
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = usbDetectionStatus.statusSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun UsbEmptyHardwareCard() {
    val ui = LocalUiCustomization.current
    OsCardSurface(accentColor = PrecisionCyan) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(ui.iconContainerShape)
                    .background(PrecisionCyan.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(AppIcons.Usb, contentDescription = null, tint = PrecisionCyan)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "No USB-C DAC Attached",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "Plug in a USB Audio Class (UAC1/UAC2) dongle or desktop DAC to grant direct USB Host permission, inspect descriptor kHz rates, and claim exclusive access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsbHardwareVolumeCard(
    volumeState: UsbHardwareVolumeState,
    syncSystemVolumeWithDac: Boolean,
    onVolumeChangePercent: (Int) -> Unit,
    onToggleMute: (Boolean) -> Unit,
    onToggleSyncSystemVolume: (Boolean) -> Unit
) {
    val accent = if (volumeState.hasUacHardwareVolume) SignalGreen else PrecisionCyan
    var sliderVal by remember(volumeState.volumePercent) {
        mutableFloatStateOf(volumeState.volumePercent.toFloat())
    }
    OsCardSurface(accentColor = accent) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "USB DAC HARDWARE GAIN & VOLUME",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent
                    )
                    Text(
                        volumeState.controlSourceLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                SpecBadgePill(
                    text = if (volumeState.isMuted) {
                        "MUTED"
                    } else {
                        "${sliderVal.roundToInt()}% (${volumeState.currentDbLabel})"
                    },
                    accentColor = if (volumeState.isMuted) AmberGold else accent
                )
            }

            Slider(
                value = sliderVal,
                onValueChange = { sliderVal = it },
                onValueChangeFinished = {
                    onVolumeChangePercent(sliderVal.roundToInt())
                },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent
                ),
                modifier = Modifier.testTag("usb_hardware_volume_slider")
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpecBadgePill(
                    text = "Range ${volumeState.minDbLabel} to ${volumeState.maxDbLabel}",
                    accentColor = PrecisionCyan
                )
                SpecBadgePill(
                    text = "Media Vol ${volumeState.systemMediaVolume}/${volumeState.systemMediaMaxVolume}",
                    accentColor = AmberGold
                )
                if (volumeState.hasUacHardwareMute) {
                    SpecBadgePill("UAC Mute Supported", SignalGreen)
                }
            }

            UsbSwitchSettingRow(
                title = "Mute USB DAC Output",
                subtitle = if (volumeState.hasUacHardwareMute) {
                    "Sends UAC Feature Unit Mute controlTransfer directly to the USB DAC."
                } else {
                    "Mutes Android USB media stream output cleanly."
                },
                checked = volumeState.isMuted,
                onCheckedChange = onToggleMute,
                testTag = "switch_usb_hardware_mute"
            )

            UsbSwitchSettingRow(
                title = "Sync Android Media Volume with USB DAC",
                subtitle = "Keeps system media volume buttons synchronized with DAC hardware gain.",
                checked = syncSystemVolumeWithDac,
                onCheckedChange = onToggleSyncSystemVolume,
                testTag = "switch_sync_usb_volume"
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SampleRateEngineCard(
    bitPerfectMode: Boolean,
    allAppsUsbBridgeEnabled: Boolean,
    autoRequestUsbPermission: Boolean,
    auxHighQualityMode: Boolean,
    backgroundServiceEnabled: Boolean,
    bypassDspInBitPerfect: Boolean,
    dsdOverPcmEnabled: Boolean,
    gaplessPlayback: Boolean,
    pauseOnUsbDetach: Boolean,
    duckOnAudioFocus: Boolean,
    usbBufferPreset: UsbBufferPreset,
    targetSampleRate: TargetSampleRate,
    targetBitDepth: TargetBitDepth,
    supportedSampleRateSet: Set<Int>,
    onSetBitPerfect: (Boolean) -> Unit,
    onSetAllAppsUsbBridge: (Boolean) -> Unit,
    onSetAutoRequestUsbPermission: (Boolean) -> Unit,
    onSetAuxHighQuality: (Boolean) -> Unit,
    onSetBackgroundService: (Boolean) -> Unit,
    onSetBypassDspInBitPerfect: (Boolean) -> Unit,
    onSetDsdOverPcm: (Boolean) -> Unit,
    onSetGapless: (Boolean) -> Unit,
    onSetPauseOnUsbDetach: (Boolean) -> Unit,
    onSetDuckOnAudioFocus: (Boolean) -> Unit,
    onSetUsbBuffer: (UsbBufferPreset) -> Unit,
    onSetTargetSampleRate: (TargetSampleRate) -> Unit,
    onSetTargetBitDepth: (TargetBitDepth) -> Unit
) {
    OsCardSurface {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            UsbSwitchSettingRow(
                title = "Bit-Perfect USB Direct (API 34+)",
                subtitle = "Bypasses Android mixer, resampler, and DSP for untouched PCM / DoP output to USB DAC.",
                checked = bitPerfectMode,
                onCheckedChange = onSetBitPerfect,
                testTag = "switch_bit_perfect"
            )

            UsbSwitchSettingRow(
                title = "Shared All-Apps USB HAL Bridge",
                subtitle = "Keeps kernel USB audio shared across YouTube, YT Music, Samsung Music & all music apps.",
                checked = allAppsUsbBridgeEnabled,
                onCheckedChange = onSetAllAppsUsbBridge,
                testTag = "switch_shared_usb_hal_bridge"
            )

            UsbSwitchSettingRow(
                title = "Auto-Request USB Host Permission on Attach",
                subtitle = "Automatically prompts Android USB Host consent when a USB-C DAC is plugged in.",
                checked = autoRequestUsbPermission,
                onCheckedChange = onSetAutoRequestUsbPermission,
                testTag = "switch_auto_usb_permission"
            )

            UsbSwitchSettingRow(
                title = "3.5mm Aux / Line-Out Hi-Fi Mode",
                subtitle = "Enables 32-bit float AudioSink & high-rate Sonic oversampling on wired Aux outputs.",
                checked = auxHighQualityMode,
                onCheckedChange = onSetAuxHighQuality,
                testTag = "switch_aux_hq"
            )

            UsbSwitchSettingRow(
                title = "Run USB Extension in Background",
                subtitle = "Keeps foreground USB DAC detection, HAL routing & Global Hi-Fi DSP alive while switching apps.",
                checked = backgroundServiceEnabled,
                onCheckedChange = onSetBackgroundService,
                testTag = "switch_background_usb_service"
            )

            UsbSwitchSettingRow(
                title = "Auto-Bypass DSP in Bit-Perfect Mode",
                subtitle = "Disables Global Hi-Fi DSP & RootlessJamesDSP automatically when Bit-Perfect is enabled.",
                checked = bypassDspInBitPerfect,
                onCheckedChange = onSetBypassDspInBitPerfect,
                testTag = "switch_usb_bypass_dsp"
            )

            UsbSwitchSettingRow(
                title = "DSD over PCM (DoP)",
                subtitle = "Packs DSD64/128 streams into 24-bit PCM frames for compatible UAC2 DACs.",
                checked = dsdOverPcmEnabled,
                onCheckedChange = onSetDsdOverPcm,
                testTag = "switch_usb_dop"
            )

            UsbSwitchSettingRow(
                title = "Pause on USB DAC Unplug / Becoming Noisy",
                subtitle = "Automatically pauses playback immediately if USB-C DAC or headphones are disconnected.",
                checked = pauseOnUsbDetach,
                onCheckedChange = onSetPauseOnUsbDetach,
                testTag = "switch_pause_on_usb_detach"
            )

            UsbSwitchSettingRow(
                title = "Auto Audio Focus & Ducking",
                subtitle = "Automatically ducks or pauses when notifications, calls, YouTube, or other apps take audio focus.",
                checked = duckOnAudioFocus,
                onCheckedChange = onSetDuckOnAudioFocus,
                testTag = "switch_duck_audio_focus"
            )

            UsbSwitchSettingRow(
                title = "Gapless Playback",
                subtitle = "Zero-gap album pre-buffering for live concerts & classical transitions.",
                checked = gaplessPlayback,
                onCheckedChange = onSetGapless,
                testTag = "switch_usb_gapless"
            )

            UsbSampleRateChips(
                targetSampleRate = targetSampleRate,
                supportedSampleRateSet = supportedSampleRateSet,
                onSetTargetSampleRate = onSetTargetSampleRate
            )

            UsbBitDepthChips(
                targetBitDepth = targetBitDepth,
                onSetTargetBitDepth = onSetTargetBitDepth
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "USB Isochronous Buffer Size",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val bufChipColors = meldFilterChipColors(PrecisionCyan)
                    UsbBufferPreset.entries.forEach { preset ->
                        val onClick = remember(preset, onSetUsbBuffer) { { onSetUsbBuffer(preset) } }
                        FilterChip(
                            selected = usbBufferPreset == preset,
                            onClick = onClick,
                            label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                            colors = bufChipColors,
                            modifier = Modifier.testTag("usb_buffer_${preset.ms}")
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HalSystemDiagnosticsCard(
    diagnostics: HalSystemDiagnostics,
    canOpenSystemSoundSettings: Boolean,
    canOpenDeveloperUsbSettings: Boolean,
    canOpenSystemEffects: Boolean,
    onRefreshHardware: () -> Unit,
    onOpenSystemSoundSettings: () -> Unit,
    onOpenDeveloperUsbSettings: () -> Unit,
    onOpenSystemEffects: () -> Unit
) {
    OsCardSurface(accentColor = PrecisionCyan) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "ANDROID AUDIO HAL & USB SYSTEM DIAGNOSTICS",
                        style = MaterialTheme.typography.labelMedium,
                        color = PrecisionCyan
                    )
                    Text(
                        "Real-time OS AudioManager & Mixer Capabilities",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = onRefreshHardware,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("refresh_hal_diag_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh HAL diagnostics")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpecBadgePill(
                    text = "HAL ${formatKhz(diagnostics.halOutputSampleRateHz)}",
                    accentColor = PrecisionCyan
                )
                if (diagnostics.halFramesPerBuffer > 0) {
                    SpecBadgePill(
                        text = "${diagnostics.halFramesPerBuffer} frames/buf",
                        accentColor = SignalGreen
                    )
                }
                SpecBadgePill(
                    text = "Mode: ${diagnostics.audioModeLabel}",
                    accentColor = AmberGold
                )
                SpecBadgePill(
                    text = if (diagnostics.musicActive) "MUSIC STREAM ACTIVE" else "STREAM IDLE",
                    accentColor = if (diagnostics.musicActive) SignalGreen else MaterialTheme.colorScheme.onSurfaceVariant
                )
                SpecBadgePill(
                    text = if (diagnostics.supportsAudioMixerAttributesApi) "API 34+ Bit-Perfect HAL Ready" else "Legacy Mixer HAL",
                    accentColor = if (diagnostics.supportsAudioMixerAttributesApi) SignalGreen else AmberGold
                )
            }

            if (canOpenSystemSoundSettings || canOpenDeveloperUsbSettings || canOpenSystemEffects) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (canOpenSystemSoundSettings) {
                        OutlinedButton(
                            onClick = onOpenSystemSoundSettings,
                            colors = meldOutlinedButtonColors(),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("open_sound_settings_button")
                        ) {
                            Text("Android Sound Settings")
                        }
                    }
                    if (canOpenDeveloperUsbSettings) {
                        OutlinedButton(
                            onClick = onOpenDeveloperUsbSettings,
                            colors = meldOutlinedButtonColors(),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("open_dev_usb_settings_button")
                        ) {
                            Text("Developer USB Audio Options")
                        }
                    }
                    if (canOpenSystemEffects) {
                        OutlinedButton(
                            onClick = onOpenSystemEffects,
                            colors = meldOutlinedButtonColors(),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("usb_open_system_effects_button")
                        ) {
                            Text("System Audio Effects")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsbSwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    val toggleRowClick = remember(checked, onCheckedChange) { { onCheckedChange(!checked) } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = toggleRowClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsbSampleRateChips(
    targetSampleRate: TargetSampleRate,
    supportedSampleRateSet: Set<Int>,
    onSetTargetSampleRate: (TargetSampleRate) -> Unit
) {
    val chipColors = meldFilterChipColors(PrecisionCyan)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Target Output Sample Rate (44.1 kHz – 384 kHz)",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TargetSampleRate.entries.forEach { rate ->
                val isHardwareSupported = rate == TargetSampleRate.AUTO ||
                    supportedSampleRateSet.contains(rate.hz)
                val onClick = remember(rate, onSetTargetSampleRate) { { onSetTargetSampleRate(rate) } }
                FilterChip(
                    selected = targetSampleRate == rate,
                    onClick = onClick,
                    label = {
                        Text(
                            text = if (isHardwareSupported) rate.badge else "${rate.badge} (Cap)",
                            style = MaterialTheme.typography.labelMedium
                        )
                    },
                    colors = chipColors,
                    modifier = Modifier.testTag("rate_chip_${rate.hz}")
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsbBitDepthChips(
    targetBitDepth: TargetBitDepth,
    onSetTargetBitDepth: (TargetBitDepth) -> Unit
) {
    val chipColors = meldFilterChipColors(AmberGold)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Output Bit Depth & Float Pipeline",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TargetBitDepth.entries.forEach { depth ->
                val onClick = remember(depth, onSetTargetBitDepth) { { onSetTargetBitDepth(depth) } }
                FilterChip(
                    selected = targetBitDepth == depth,
                    onClick = onClick,
                    label = { Text(depth.label, style = MaterialTheme.typography.labelSmall) },
                    colors = chipColors
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DacCapabilityMatrixCard(
    endpoint: AudioOutputEndpoint,
    hasUnpermittedUsbDac: Boolean = false,
    onProbeAgain: () -> Unit
) {
    val ui = LocalUiCustomization.current
    val supportedRateSet = remember(endpoint) { endpoint.supportedSampleRates.toSet() }
    val bitPerfectRateSet = remember(endpoint) { endpoint.bitPerfectMixerRates.toSet() }
    val encodingsLabel = remember(endpoint) { endpoint.supportedEncodings.joinToString(", ") }
    OsCardSurface(accentColor = PrecisionCyan) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DETECTED DAC kHz CAPABILITY",
                        style = MaterialTheme.typography.labelMedium,
                        color = PrecisionCyan
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Up to ${formatKhz(endpoint.maxSupportedSampleRateHz)}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                OutlinedButton(
                    onClick = onProbeAgain,
                    colors = meldOutlinedButtonColors(),
                    modifier = Modifier.testTag("probe_khz_button")
                ) {
                    Text("Probe kHz")
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Source: ${endpoint.detectionSource} • $encodingsLabel • ${endpoint.maxChannels}ch",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (hasUnpermittedUsbDac && endpoint.category == OutputEndpointCategory.USB_DAC) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Grant USB Host permission below to inspect full UAC hardware clock & 24/32-bit descriptors.",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberGold
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ALL_KHZ_TIERS.forEach { hz ->
                    val supported = supportedRateSet.contains(hz)
                    val bitPerfect = bitPerfectRateSet.contains(hz)
                    val bg = when {
                        bitPerfect -> SignalGreen.copy(alpha = 0.16f)
                        supported -> PrecisionCyan.copy(alpha = 0.15f)
                        ui.isDarkTheme -> Color.White.copy(alpha = 0.08f)
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    }
                    val border = when {
                        bitPerfect -> SignalGreen.copy(alpha = 0.65f)
                        supported -> PrecisionCyan.copy(alpha = 0.55f)
                        ui.isDarkTheme -> Color.White.copy(alpha = 0.24f)
                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)
                    }
                    val txtColor = when {
                        bitPerfect -> SignalGreen
                        supported -> PrecisionCyan
                        ui.isDarkTheme -> Color.White.copy(alpha = 0.72f)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f)
                    }
                    Box(
                        modifier = Modifier
                            .clip(ui.badgeShape)
                            .background(bg)
                            .border(1.dp, border, ui.badgeShape)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (bitPerfect) "${formatKhz(hz)} • BP" else formatKhz(hz),
                            style = MaterialTheme.typography.labelMedium,
                            color = txtColor,
                            fontWeight = if (supported) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EndpointCard(
    endpoint: AudioOutputEndpoint,
    onSelect: () -> Unit
) {
    val accent = when (endpoint.category) {
        OutputEndpointCategory.USB_DAC -> PrecisionCyan
        OutputEndpointCategory.AUX_WIRED -> SignalGreen
        OutputEndpointCategory.BLUETOOTH -> StudioViolet
        else -> AmberGold
    }
    OsCardSurface(
        accentColor = accent,
        selected = endpoint.isSelected,
        containerColor = if (endpoint.isSelected) accent.copy(alpha = 0.14f) else null,
        contentPadding = 14.dp,
        modifier = Modifier
            .testTag("endpoint_card_${endpoint.deviceId}")
            .clickable(onClick = onSelect)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StyledFeatureIconBadge(
                icon = endpointIcon(endpoint.category),
                tint = accent,
                size = 42.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = endpoint.productName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    SpecBadgePill(
                        text = "MAX ${formatKhz(endpoint.maxSupportedSampleRateHz).uppercase()}",
                        accentColor = accent
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                val ratesSummary = remember(endpoint.deviceId, endpoint.supportedSampleRates) {
                    endpoint.supportedSampleRates.joinToString(", ") {
                        val k = it / 1000.0
                        if (k % 1.0 == 0.0) "${k.toInt()}k" else String.format(Locale.US, "%.1fk", k)
                    }
                }
                Text(
                    text = "${endpoint.typeLabel} • ${endpoint.maxChannels}ch • $ratesSummary",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (endpoint.isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Selected output",
                    tint = accent
                )
            }
        }
    }
}

@Composable
private fun UsbHostHardwareCard(
    device: UsbDacHardwareInfo,
    onRequestPermission: () -> Unit,
    onToggleExclusiveClaim: () -> Unit
) {
    OsCardSurface(
        accentColor = if (device.isExclusiveClaimed) SignalGreen else PrecisionCyan,
        selected = device.isExclusiveClaimed,
        contentPadding = 14.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        device.productName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "${device.manufacturerName} • VID ${device.vendorIdHex} PID ${device.productIdHex}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SpecBadgePill(
                    text = device.uacVersionLabel,
                    accentColor = PrecisionCyan
                )
            }

            if (device.uacDetectedSampleRates.isNotEmpty() || device.uacBitResolutions.isNotEmpty()) {
                val uacSummary = remember(
                    device.deviceKey,
                    device.uacDetectedSampleRates,
                    device.uacBitResolutions
                ) {
                    val ratesPart = if (device.uacDetectedSampleRates.isNotEmpty()) {
                        val maxUac = device.uacDetectedSampleRates.maxOrNull() ?: 48000
                        val joined = device.uacDetectedSampleRates.joinToString(", ") { formatKhz(it) }
                        "up to ${formatKhz(maxUac)} ($joined)"
                    } else {
                        "clock range queried via HAL"
                    }
                    val bitsPart = if (device.uacBitResolutions.isNotEmpty()) {
                        " • " + device.uacBitResolutions.joinToString(", ") { "${it}-bit" }
                    } else {
                        ""
                    }
                    "UAC Descriptor Detected: $ratesPart$bitsPart"
                }
                Text(
                    text = uacSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalGreen
                )
            }

            val isoOutCount = remember(device.deviceKey, device.interfaces) {
                device.interfaces.count { it.hasIsochronousOut }
            }
            Text(
                text = buildString {
                    append("${device.interfaces.size} USB interfaces ($isoOutCount Isochronous Audio OUT)")
                    if (device.uacFeatureUnitId > 0) {
                        append(" • Feature Unit #${device.uacFeatureUnitId}")
                        if (device.hasHardwareVolumeControl) append(" Vol")
                        if (device.hasHardwareMuteControl) append(" Mute")
                    }
                    if (device.usedAlsaFallback) {
                        append(" • ALSA stream0 merged")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!device.hasPermission) {
                    val grantBg = MaterialTheme.colorScheme.primary
                    Button(
                        onClick = onRequestPermission,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = grantBg,
                            contentColor = contrastOnColor(grantBg)
                        ),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(AppIcons.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Grant USB Access")
                    }
                } else {
                    val claimBg = if (device.isExclusiveClaimed) SignalGreen else MaterialTheme.colorScheme.primary
                    Button(
                        onClick = onToggleExclusiveClaim,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = claimBg,
                            contentColor = contrastOnColor(claimBg)
                        ),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(
                            if (device.isExclusiveClaimed) Icons.Rounded.Lock else AppIcons.LockOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (device.isExclusiveClaimed) {
                                "Release Exclusive Lock (#${device.claimedInterfaceId})"
                            } else {
                                "Claim Exclusive USB Lock"
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignalLabCard(
    state: SignalLabState,
    onSelectTone: (TestToneType) -> Unit,
    onSelectRate: (Int) -> Unit,
    onSelectBitDepth: (Int) -> Unit,
    onTogglePlay: () -> Unit
) {
    val ui = LocalUiCustomization.current
    OsCardSurface(accentColor = if (state.isPlaying) SignalGreen else AmberGold) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(AppIcons.GraphicEq, contentDescription = null, tint = AmberGold)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "PCM Hardware Test Generator",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                SpecBadgePill(
                    text = if (state.isPlaying) "STREAMING" else "IDLE",
                    accentColor = if (state.isPlaying) SignalGreen else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val toneChipColors = meldFilterChipColors(ui.primaryAccent)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TestToneType.entries.forEach { tone ->
                    val onClick = remember(tone, onSelectTone) { { onSelectTone(tone) } }
                    FilterChip(
                        selected = state.selectedTone == tone,
                        onClick = onClick,
                        label = { Text(tone.label, style = MaterialTheme.typography.labelSmall) },
                        colors = toneChipColors
                    )
                }
            }

            Text("Test Sample Rate", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val labRateChipColors = meldFilterChipColors(PrecisionCyan)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LAB_SAMPLE_RATES.forEach { rate ->
                    val onClick = remember(rate, onSelectRate) { { onSelectRate(rate) } }
                    FilterChip(
                        selected = state.sampleRateHz == rate,
                        onClick = onClick,
                        label = { Text(formatKhz(rate), style = MaterialTheme.typography.labelSmall) },
                        colors = labRateChipColors
                    )
                }
            }

            Text("Test Bit Depth", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val labDepthChipColors = meldFilterChipColors(AmberGold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LAB_BIT_DEPTHS.forEach { (bits, lbl) ->
                    val onClick = remember(bits, onSelectBitDepth) { { onSelectBitDepth(bits) } }
                    FilterChip(
                        selected = state.bitDepthBits == bits,
                        onClick = onClick,
                        label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                        colors = labDepthChipColors
                    )
                }
            }

            Text(
                text = if (state.isPlaying) {
                    "${state.statusMessage} • Buf ${state.bufferSizeFrames} fr • Underruns ${state.underrunCount}"
                } else {
                    state.statusMessage
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (state.isPlaying) SignalGreen else MaterialTheme.colorScheme.onSurfaceVariant
            )

            val playBtnBg = if (state.isPlaying) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            Button(
                onClick = onTogglePlay,
                colors = ButtonDefaults.buttonColors(
                    containerColor = playBtnBg,
                    contentColor = contrastOnColor(playBtnBg)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("signal_lab_play_button")
            ) {
                Icon(
                    imageVector = if (state.isPlaying) AppIcons.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (state.isPlaying) "Stop Hardware Signal Test" else "Play Reference Signal on DAC")
            }
        }
    }
}
