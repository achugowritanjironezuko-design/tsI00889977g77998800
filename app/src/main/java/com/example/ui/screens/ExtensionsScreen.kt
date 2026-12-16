package com.example.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.ActiveAudioSessionInfo
import com.example.data.model.AudioOutputEndpoint
import com.example.data.model.DacSettings
import com.example.data.model.GlobalAudioEnhancerState
import com.example.data.model.GlobalDspPreset
import com.example.data.model.MusicExtensionAppInfo
import com.example.data.model.OutputEndpointCategory
import com.example.data.model.RootlessJamesDspState
import com.example.data.model.UsbDacHardwareInfo
import com.example.ui.Lock120HzScrollEffect
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AppIcons
import com.example.ui.theme.LocalUiCustomization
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

@Composable
fun ExtensionsScreen(
    dacSettings: DacSettings,
    endpoints: List<AudioOutputEndpoint>,
    usbDevices: List<UsbDacHardwareInfo>,
    rootlessState: RootlessJamesDspState,
    globalEnhancerState: GlobalAudioEnhancerState = GlobalAudioEnhancerState(),
    discoveredMusicApps: List<MusicExtensionAppInfo>,
    activeAudioSessions: List<ActiveAudioSessionInfo>,
    canOpenSystemEffects: Boolean = true,
    onToggleAllAppsUsbBridge: (Boolean) -> Unit,
    onToggleGlobalAllAppsHifi: (Boolean) -> Unit = {},
    onSelectGlobalDspPreset: (GlobalDspPreset) -> Unit = {},
    onSetGlobalPreampGainDb: (Float) -> Unit = {},
    onRefreshExtensions: () -> Unit,
    onOpenRootlessJamesDsp: () -> Unit,
    onDownloadRootlessJamesDsp: () -> Unit,
    onOpenSystemEffects: () -> Unit,
    onLaunchMusicApp: (String) -> Unit,
    onOpenUsbDacTab: () -> Unit,
    bottomPadding: Dp
) {
    val activeUsbEndpoint = remember(endpoints) {
        endpoints.firstOrNull { it.category == OutputEndpointCategory.USB_DAC }
    }
    val activeHardwareClaimed = remember(usbDevices) {
        usbDevices.any { it.isExclusiveClaimed }
    }
    val contentPadding = remember(bottomPadding) {
        PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding + 16.dp)
    }

    // Extract only primitive slices needed by child items to preserve skippability
    val oneUiViewingHeaderEnabled = dacSettings.oneUiViewingHeaderEnabled
    val allAppsUsbBridgeEnabled = dacSettings.allAppsUsbBridgeEnabled
    val globalAllAppsHifiEnabled = dacSettings.globalAllAppsHifiEnabled
    val globalDspPreset = dacSettings.globalDspPreset
    val globalPreampGainDb = dacSettings.globalPreampGainDb

    val listState = rememberLazyListState()
    Lock120HzScrollEffect(listState)
    LazyColumn(
        state = listState,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "ext_header", contentType = "header") {
            ExtensionsHeader(
                oneUiViewingHeaderEnabled = oneUiViewingHeaderEnabled,
                onRefreshExtensions = onRefreshExtensions
            )
        }

        item(key = "all_apps_bridge_card", contentType = "bridge") {
            AllAppsUsbBridgeCard(
                allAppsUsbBridgeEnabled = allAppsUsbBridgeEnabled,
                activeUsbEndpoint = activeUsbEndpoint,
                activeHardwareClaimed = activeHardwareClaimed,
                onToggleAllAppsUsbBridge = onToggleAllAppsUsbBridge,
                onOpenUsbDacTab = onOpenUsbDacTab
            )
        }

        item(key = "global_hifi_engine_card", contentType = "global_hifi") {
            GlobalAllAppsHifiCard(
                enabled = globalAllAppsHifiEnabled,
                selectedPreset = globalDspPreset,
                preampGainDb = globalPreampGainDb,
                enhancerState = globalEnhancerState,
                onToggleEnabled = onToggleGlobalAllAppsHifi,
                onSelectPreset = onSelectGlobalDspPreset,
                onSetPreampGainDb = onSetGlobalPreampGainDb
            )
        }

        item(key = "rootless_dsp_card", contentType = "dsp") {
            RootlessJamesDspCard(
                rootlessState = rootlessState,
                canOpenSystemEffects = canOpenSystemEffects,
                onOpenRootlessJamesDsp = onOpenRootlessJamesDsp,
                onDownloadRootlessJamesDsp = onDownloadRootlessJamesDsp,
                onOpenSystemEffects = onOpenSystemEffects
            )
        }

        item(key = "live_sessions_header", contentType = "section_header") {
            Text(
                text = "LIVE AUDIO CAPTURE SESSIONS (${activeAudioSessions.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (activeAudioSessions.isEmpty()) {
            item(key = "live_sessions_empty", contentType = "empty_session") {
                EmptyAudioSessionsCard()
            }
        } else {
            items(
                activeAudioSessions,
                key = { "${it.usageLabel}_${it.contentTypeLabel}_${it.summary}" },
                contentType = { "session" }
            ) { session ->
                ActiveAudioSessionCard(session = session)
            }
        }

        item(key = "music_apps_header", contentType = "section_header") {
            Column {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "SUPPORTED & INSTALLED MUSIC APPS (${discoveredMusicApps.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        items(discoveredMusicApps, key = { it.packageName }, contentType = { "music_app" }) { appInfo ->
            val launchApp = remember(appInfo.packageName, onLaunchMusicApp) {
                { onLaunchMusicApp(appInfo.packageName) }
            }
            MusicAppExtensionCard(
                appInfo = appInfo,
                onLaunch = launchApp
            )
        }
    }
}

@Composable
private fun ExtensionsHeader(
    oneUiViewingHeaderEnabled: Boolean,
    onRefreshExtensions: () -> Unit
) {
    OsScreenHeader(
        title = "USB Audio Extensions",
        subtitle = "System-wide Hi-Fi audio engine & USB HAL bridge for YouTube, YT Music, Samsung Music, Spotify & all apps",
        oneUiViewingHeaderEnabled = oneUiViewingHeaderEnabled,
        trailing = {
            IconButton(
                onClick = onRefreshExtensions,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("refresh_extensions_button")
            ) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "Refresh extensions",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllAppsUsbBridgeCard(
    allAppsUsbBridgeEnabled: Boolean,
    activeUsbEndpoint: AudioOutputEndpoint?,
    activeHardwareClaimed: Boolean,
    onToggleAllAppsUsbBridge: (Boolean) -> Unit,
    onOpenUsbDacTab: () -> Unit
) {
    val ui = LocalUiCustomization.current
    val toggleRowClick = remember(allAppsUsbBridgeEnabled, onToggleAllAppsUsbBridge) {
        { onToggleAllAppsUsbBridge(!allAppsUsbBridgeEnabled) }
    }

    OsCardSurface(
        accentColor = ui.primaryAccent,
        selected = allAppsUsbBridgeEnabled
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = toggleRowClick),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    StyledFeatureIconBadge(
                        icon = AppIcons.Usb,
                        tint = ui.primaryAccent,
                        size = 42.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            "All-Apps USB DAC Bridge",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "YouTube • YT Music • Samsung Music • Spotify • All Apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = allAppsUsbBridgeEnabled,
                    onCheckedChange = onToggleAllAppsUsbBridge,
                    modifier = Modifier.testTag("all_apps_usb_bridge_switch")
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpecBadgePill(
                    text = if (activeUsbEndpoint != null) {
                        "USB DAC: ${activeUsbEndpoint.productName}"
                    } else {
                        "USB DAC: Ready / Plug-and-Play"
                    },
                    accentColor = if (activeUsbEndpoint != null) SignalGreen else AmberGold
                )
                if (activeHardwareClaimed) {
                    SpecBadgePill(
                        text = "UAC DESCRIPTORS VERIFIED",
                        accentColor = SignalGreen
                    )
                }
                SpecBadgePill(
                    text = if (allAppsUsbBridgeEnabled) {
                        "SHARED USB HAL + EFFECTS ACTIVE"
                    } else {
                        "BIT-PERFECT DIRECT MODE"
                    },
                    accentColor = PrecisionCyan
                )
            }

            Text(
                text = if (allAppsUsbBridgeEnabled) {
                    "USB Extension keeps the kernel USB Audio HAL shared across YouTube, YouTube Music, Samsung Music, Spotify, and every music player on this device so both USB DAC output and Hi-Fi DSP stay active together."
                } else {
                    "Bit-Perfect direct mixer is prioritized when enabled on compatible USB DACs; switch Shared USB HAL back ON anytime to keep Hi-Fi DSP processing active system-wide across all apps."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = onOpenUsbDacTab,
                colors = meldOutlinedButtonColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("extensions_open_usb_dac_button")
            ) {
                Icon(AppIcons.Usb, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Inspect USB DAC Hardware & Claim Controls")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlobalAllAppsHifiCard(
    enabled: Boolean,
    selectedPreset: GlobalDspPreset,
    preampGainDb: Float,
    enhancerState: GlobalAudioEnhancerState,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (GlobalDspPreset) -> Unit,
    onSetPreampGainDb: (Float) -> Unit
) {
    val toggleClick = remember(enabled, onToggleEnabled) { { onToggleEnabled(!enabled) } }
    val accent = when {
        enhancerState.isBypassedForBitPerfect -> AmberGold
        enhancerState.isAttached -> SignalGreen
        else -> PrecisionCyan
    }
    OsCardSurface(
        accentColor = accent,
        selected = enabled && enhancerState.isAttached
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = toggleClick),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    StyledFeatureIconBadge(
                        icon = AppIcons.HighQuality,
                        tint = accent,
                        size = 42.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            "Global All-Apps Hi-Fi Audio Engine",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "Enhances YouTube, YouTube Music, Samsung Music & all media apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("global_hifi_switch")
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpecBadgePill(
                    text = when {
                        enhancerState.isBypassedForBitPerfect -> "BIT-PERFECT BYPASS"
                        enhancerState.isAttached -> "MIX #0 LIVE"
                        enabled -> "INITIALIZING"
                        else -> "DISABLED"
                    },
                    accentColor = accent
                )
                SpecBadgePill(
                    text = enhancerState.backendLabel,
                    accentColor = PrecisionCyan
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "System Mastering EQ Preset (10-Band + Multi-Band Limiter)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val chipColors = meldFilterChipColors(accent)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlobalDspPreset.entries.forEach { preset ->
                        val onSelect = remember(preset, onSelectPreset) { { onSelectPreset(preset) } }
                        FilterChip(
                            selected = selectedPreset == preset,
                            onClick = onSelect,
                            label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                            colors = chipColors,
                            modifier = Modifier.testTag("global_preset_${preset.key}")
                        )
                    }
                }
                Text(
                    text = selectedPreset.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val formattedGain = String.format(Locale.US, "%+.1f dB", preampGainDb)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Preamp Headroom & Limiter Drive",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    SpecBadgePill(text = formattedGain, accentColor = PrecisionCyan)
                }
                Slider(
                    value = preampGainDb,
                    onValueChange = { raw ->
                        val snapped = (raw * 2f).roundToInt() / 2f
                        onSetPreampGainDb(snapped)
                    },
                    valueRange = -6.0f..6.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent
                    ),
                    modifier = Modifier.testTag("global_preamp_slider")
                )
                Text(
                    text = "Applies real Android DynamicsProcessing / Equalizer on Mix Session #0 with brickwall anti-clipping (-0.5 dB ceiling). Auto-bypasses when Bit-Perfect USB Direct is enabled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RootlessJamesDspCard(
    rootlessState: RootlessJamesDspState,
    canOpenSystemEffects: Boolean,
    onOpenRootlessJamesDsp: () -> Unit,
    onDownloadRootlessJamesDsp: () -> Unit,
    onOpenSystemEffects: () -> Unit
) {
    StyledFeatureCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StyledFeatureIconBadge(
                    icon = AppIcons.GraphicEq,
                    tint = StudioViolet,
                    size = 44.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "RootlessJamesDSP",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        SpecBadgePill(
                            text = if (rootlessState.isInstalled) {
                                rootlessState.versionName?.let { "v$it" } ?: "INSTALLED"
                            } else {
                                "NOT INSTALLED"
                            },
                            accentColor = if (rootlessState.isInstalled) SignalGreen else AmberGold
                        )
                    }
                    Text(
                        "External System EQ & Crossfeed Extension",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpecBadgePill(
                    text = if (rootlessState.activeAudioSessionId > 0) {
                        "AUDIO SESSION #${rootlessState.activeAudioSessionId}"
                    } else {
                        "SESSION IDLE"
                    },
                    accentColor = PrecisionCyan
                )
                SpecBadgePill(
                    text = if (rootlessState.playbackCaptureAllowed) "CAPTURE ALLOWED" else "CAPTURE OFF",
                    accentColor = SignalGreen
                )
            }

            Text(
                text = "RootlessJamesDSP processes Parametric EQ, AutoEQ, Convolver, and Headphone Crossfeed system-wide across all music apps by default. No duplicate internal EQ or Crossfeed runs inside USB Extension.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (rootlessState.isInstalled) {
                    val primaryBg = MaterialTheme.colorScheme.primary
                    Button(
                        onClick = onOpenRootlessJamesDsp,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = primaryBg,
                            contentColor = contrastOnColor(primaryBg)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_rootless_jamesdsp_button")
                    ) {
                        Icon(AppIcons.Extension, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open RootlessJamesDSP")
                    }
                } else {
                    Button(
                        onClick = onDownloadRootlessJamesDsp,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StudioViolet,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("get_rootless_jamesdsp_button")
                    ) {
                        Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Get RootlessJamesDSP")
                    }
                }
            }

            if (canOpenSystemEffects) {
                OutlinedButton(
                    onClick = onOpenSystemEffects,
                    colors = meldOutlinedButtonColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_system_effects_button")
                ) {
                    Icon(AppIcons.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open System Audio Effects Panel")
                }
            }
        }
    }
}

@Composable
private fun EmptyAudioSessionsCard() {
    OsCardSurface(contentPadding = 14.dp) {
        Text(
            text = "No active playback streams detected right now. Start playing music in Meld, Samsung Music, or USB Extension to see live USB HAL & RootlessJamesDSP capture sessions.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ActiveAudioSessionCard(
    session: ActiveAudioSessionInfo
) {
    OsCardSurface(
        accentColor = if (session.isActive) SignalGreen else AmberGold,
        contentPadding = 12.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (session.isActive) SignalGreen else AmberGold)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${session.usageLabel} • ${session.contentTypeLabel}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    session.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MusicAppExtensionCard(
    appInfo: MusicExtensionAppInfo,
    onLaunch: () -> Unit
) {
    val ui = LocalUiCustomization.current
    OsCardSurface(
        accentColor = if (appInfo.isPriorityPartner) ui.primaryAccent else null,
        selected = appInfo.isPriorityPartner,
        contentPadding = 14.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StyledFeatureIconBadge(
                icon = if (appInfo.isPriorityPartner) AppIcons.LibraryMusic else AppIcons.MusicNote,
                tint = if (appInfo.isPriorityPartner) ui.primaryAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                size = 42.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = appInfo.appName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    SpecBadgePill(
                        text = if (appInfo.isInstalled) "READY" else "COMPATIBLE",
                        accentColor = if (appInfo.isInstalled) SignalGreen else AmberGold
                    )
                }
                Text(
                    text = "${appInfo.roleLabel} • ${appInfo.usbRoutingNote}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (appInfo.isInstalled) {
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onLaunch,
                    colors = meldOutlinedButtonColors(),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("launch_music_app_${appInfo.packageName}")
                ) {
                    Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Launch")
                }
            } else {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Supported via system USB HAL",
                    tint = PrecisionCyan.copy(alpha = 0.65f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
