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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.example.data.model.AnimationProfile
import com.example.data.model.DacSettings
import com.example.data.model.MediaVisualQuality
import com.example.data.model.SignalPathState
import com.example.data.model.UiAccentColor
import com.example.data.model.UiDesignStyle
import com.example.data.model.UiIconStyle
import com.example.data.model.UsbBufferPreset
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AppIcons
import com.example.ui.theme.AquamorphicTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.LiquidCyan
import com.example.ui.theme.LocalUiCustomization
import com.example.ui.theme.NeverSettleRed
import com.example.ui.Lock120HzScrollEffect
import com.example.ui.theme.OneUiSapphire
import com.example.ui.theme.OsScreenHeader
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.contrastOnColor
import com.example.ui.theme.meldFilterChipColors
import kotlin.math.roundToInt

private val IconSquircleShape = RoundedCornerShape(percent = 36)
private val IconPebbleShape = RoundedCornerShape(
    topStartPercent = 44,
    topEndPercent = 24,
    bottomStartPercent = 24,
    bottomEndPercent = 44
)
private val IconAdaptiveShape = RoundedCornerShape(4.dp)
private val PreviewRowShape = RoundedCornerShape(14.dp)

@Composable
fun EngineSettingsScreen(
    dacSettings: DacSettings,
    signalPath: SignalPathState,
    activeRefreshRateHz: Float? = null,
    isBackgroundServiceForeground: Boolean = false,
    isThermalThrottled: Boolean = false,
    onSetBitPerfect: (Boolean) -> Unit = {},
    onSetAllAppsUsbBridge: (Boolean) -> Unit = {},
    onSetGlobalAllAppsHifi: (Boolean) -> Unit = {},
    onSetBypassDspInBitPerfect: (Boolean) -> Unit,
    onSetDsdOverPcm: (Boolean) -> Unit,
    onSetGapless: (Boolean) -> Unit,
    onSetPauseOnUsbDetach: (Boolean) -> Unit = {},
    onSetDuckOnAudioFocus: (Boolean) -> Unit = {},
    onSetUsbBuffer: (UsbBufferPreset) -> Unit,
    onSetMediaVisualQuality: (MediaVisualQuality) -> Unit = {},
    onSetBackgroundService: (Boolean) -> Unit = {},
    onSetDarkTheme: (Boolean) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetUiDesignStyle: (UiDesignStyle) -> Unit = {},
    onSetUiAccentColor: (UiAccentColor) -> Unit = {},
    onSetUiIconStyle: (UiIconStyle) -> Unit = {},
    onSetAnimationProfile: (AnimationProfile) -> Unit = {},
    onSetDynamicPillEnabled: (Boolean) -> Unit = {},
    onSetLiquidGlassEffectsEnabled: (Boolean) -> Unit = {},
    onSetOneUiViewingHeaderEnabled: (Boolean) -> Unit = {},
    onSetPerformanceTurbo: (Boolean) -> Unit = {},
    onOpenSystemEffects: () -> Unit = {},
    bottomPadding: Dp
) {
    val listState = rememberLazyListState()
    Lock120HzScrollEffect(listState)
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "engine_header", contentType = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OsScreenHeader(
                    title = "Engine & OS Environment",
                    subtitle = "One UI 9, iOS 27 Liquid Glass, ColorOS 16 & OxygenOS 16 authentic environments & USB telemetry",
                    oneUiViewingHeaderEnabled = dacSettings.oneUiViewingHeaderEnabled
                )
                EnvironmentModeQuickBar(
                    activeStyle = dacSettings.uiDesignStyle,
                    onSelectStyle = onSetUiDesignStyle
                )
            }
        }

        if (dacSettings.uiDesignStyle != UiDesignStyle.STUDIO_OBSIDIAN) {
            item(key = "os_native_features", contentType = "os_features") {
                OsNativeFeaturesPanel(
                    dacSettings = dacSettings,
                    signalPath = signalPath,
                    activeRefreshRateHz = activeRefreshRateHz,
                    isThermalThrottled = isThermalThrottled,
                    onSetBitPerfect = onSetBitPerfect,
                    onSetAllAppsUsbBridge = onSetAllAppsUsbBridge,
                    onSetBackgroundService = onSetBackgroundService,
                    onSetGapless = onSetGapless,
                    onSetUsbBuffer = onSetUsbBuffer,
                    onSetMediaVisualQuality = onSetMediaVisualQuality,
                    onSetDarkTheme = onSetDarkTheme,
                    onSetDynamicPillEnabled = onSetDynamicPillEnabled,
                    onSetLiquidGlassEffectsEnabled = onSetLiquidGlassEffectsEnabled,
                    onSetOneUiViewingHeaderEnabled = onSetOneUiViewingHeaderEnabled,
                    onSetPerformanceTurbo = onSetPerformanceTurbo,
                    onOpenSystemEffects = onOpenSystemEffects
                )
            }
        }

        item(key = "env_studio_card", contentType = "studio") {
            EnvironmentStudioCard(
                uiDesignStyle = dacSettings.uiDesignStyle,
                uiAccentColor = dacSettings.uiAccentColor,
                uiIconStyle = dacSettings.uiIconStyle,
                animationProfile = dacSettings.animationProfile,
                activeRefreshRateHz = activeRefreshRateHz,
                dynamicPillEnabled = dacSettings.dynamicPillEnabled,
                liquidGlassEffectsEnabled = dacSettings.liquidGlassEffectsEnabled,
                oneUiViewingHeaderEnabled = dacSettings.oneUiViewingHeaderEnabled,
                performanceTurboEnabled = dacSettings.performanceTurboEnabled,
                isThermalThrottled = isThermalThrottled,
                onSetUiDesignStyle = onSetUiDesignStyle,
                onSetUiAccentColor = onSetUiAccentColor,
                onSetUiIconStyle = onSetUiIconStyle,
                onSetAnimationProfile = onSetAnimationProfile,
                onSetDynamicPillEnabled = onSetDynamicPillEnabled,
                onSetLiquidGlassEffectsEnabled = onSetLiquidGlassEffectsEnabled,
                onSetOneUiViewingHeaderEnabled = onSetOneUiViewingHeaderEnabled
            )
        }

        item(key = "signal_path_card", contentType = "telemetry") {
            SignalPathCard(signalPath = signalPath)
        }

        item(key = "playback_usb_engine", contentType = "settings_group") {
            PlaybackUsbEngineCard(
                globalAllAppsHifiEnabled = dacSettings.globalAllAppsHifiEnabled,
                bypassDspInBitPerfect = dacSettings.bypassDspInBitPerfect,
                dsdOverPcmEnabled = dacSettings.dsdOverPcmEnabled,
                gaplessPlayback = dacSettings.gaplessPlayback,
                pauseOnUsbDetach = dacSettings.pauseOnUsbDetach,
                duckOnAudioFocus = dacSettings.duckOnAudioFocus,
                backgroundServiceEnabled = dacSettings.backgroundServiceEnabled,
                isBackgroundServiceForeground = isBackgroundServiceForeground,
                usbBufferPreset = dacSettings.usbBufferPreset,
                onSetGlobalAllAppsHifi = onSetGlobalAllAppsHifi,
                onSetBypassDspInBitPerfect = onSetBypassDspInBitPerfect,
                onSetDsdOverPcm = onSetDsdOverPcm,
                onSetGapless = onSetGapless,
                onSetPauseOnUsbDetach = onSetPauseOnUsbDetach,
                onSetDuckOnAudioFocus = onSetDuckOnAudioFocus,
                onSetBackgroundService = onSetBackgroundService,
                onSetUsbBuffer = onSetUsbBuffer
            )
        }

        item(key = "appearance_display", contentType = "settings_group") {
            DisplayPerformanceCard(
                activeRefreshRateHz = activeRefreshRateHz,
                isThermalThrottled = isThermalThrottled,
                mediaVisualQuality = dacSettings.mediaVisualQuality,
                performanceTurboEnabled = dacSettings.performanceTurboEnabled,
                darkTheme = dacSettings.darkTheme,
                dynamicColor = dacSettings.dynamicColor,
                onSetMediaVisualQuality = onSetMediaVisualQuality,
                onSetPerformanceTurbo = onSetPerformanceTurbo,
                onSetDarkTheme = onSetDarkTheme,
                onSetDynamicColor = onSetDynamicColor
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnvironmentStudioCard(
    uiDesignStyle: UiDesignStyle,
    uiAccentColor: UiAccentColor,
    uiIconStyle: UiIconStyle,
    animationProfile: AnimationProfile,
    activeRefreshRateHz: Float?,
    dynamicPillEnabled: Boolean,
    liquidGlassEffectsEnabled: Boolean,
    oneUiViewingHeaderEnabled: Boolean,
    performanceTurboEnabled: Boolean,
    isThermalThrottled: Boolean,
    onSetUiDesignStyle: (UiDesignStyle) -> Unit,
    onSetUiAccentColor: (UiAccentColor) -> Unit,
    onSetUiIconStyle: (UiIconStyle) -> Unit,
    onSetAnimationProfile: (AnimationProfile) -> Unit,
    onSetDynamicPillEnabled: (Boolean) -> Unit,
    onSetLiquidGlassEffectsEnabled: (Boolean) -> Unit,
    onSetOneUiViewingHeaderEnabled: (Boolean) -> Unit
) {
    val ui = LocalUiCustomization.current
    StyledFeatureCard(accentBorderColor = ui.primaryAccent) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            EnvironmentStudioHeaderRow(
                uiDesignStyle = uiDesignStyle,
                animationProfile = animationProfile,
                activeRefreshRateHz = activeRefreshRateHz,
                performanceTurboEnabled = performanceTurboEnabled,
                isThermalThrottled = isThermalThrottled
            )

            EnvironmentModeQuickBar(
                activeStyle = uiDesignStyle,
                onSelectStyle = onSetUiDesignStyle
            )

            EnvironmentStyleBadgesRow(
                uiDesignStyle = uiDesignStyle,
                primaryAccent = ui.primaryAccent,
                secondaryAccent = ui.secondaryAccent
            )

            AccentColorPickerSection(
                selectedAccent = uiAccentColor,
                onSelectAccent = onSetUiAccentColor
            )

            IconGeometryPickerSection(
                selectedIconStyle = uiIconStyle,
                primaryAccent = ui.primaryAccent,
                onSelectIconStyle = onSetUiIconStyle
            )

            AnimationProfilePickerSection(
                selectedProfile = animationProfile,
                primaryAccent = ui.primaryAccent,
                onSelectProfile = onSetAnimationProfile
            )

            SettingToggleRow(
                title = "OS Live Pill (Now Bar / Island / Fluid Cloud / Live Alerts)",
                subtitle = "Shows a live interactive USB DAC capsule & 1-tap Environment Switcher at the top.",
                checked = dynamicPillEnabled,
                onCheckedChange = onSetDynamicPillEnabled,
                tag = "setting_dynamic_pill"
            )

            SettingToggleRow(
                title = "Liquid Glass Specular Sheen",
                subtitle = "Adds luminous frosted rim lighting and glass depth across cards and navigation dock.",
                checked = liquidGlassEffectsEnabled,
                onCheckedChange = onSetLiquidGlassEffectsEnabled,
                tag = "setting_liquid_glass"
            )

            SettingToggleRow(
                title = "One UI 9 Comfort Header",
                subtitle = "Expands top viewing space and display headers for effortless one-handed reach.",
                checked = oneUiViewingHeaderEnabled,
                onCheckedChange = onSetOneUiViewingHeaderEnabled,
                tag = "setting_one_ui_header"
            )

            LiveIconPreviewRow(
                uiIconStyle = uiIconStyle,
                animationProfile = animationProfile,
                primaryAccent = ui.primaryAccent
            )
        }
    }
}

@Composable
private fun EnvironmentStudioHeaderRow(
    uiDesignStyle: UiDesignStyle,
    animationProfile: AnimationProfile,
    activeRefreshRateHz: Float?,
    performanceTurboEnabled: Boolean,
    isThermalThrottled: Boolean
) {
    val ui = LocalUiCustomization.current
    val iconPreviewBrush = remember(ui.primaryAccent) {
        Brush.verticalGradient(
            colors = listOf(Color.White.copy(alpha = 0.55f), ui.primaryAccent.copy(alpha = 0.5f))
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_art_oneui9),
                contentDescription = "USB Extension Icon Preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(ui.iconContainerShape)
                    .border(
                        1.dp,
                        iconPreviewBrush,
                        ui.iconContainerShape
                    )
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    "OS ENVIRONMENT STUDIO",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    uiDesignStyle.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    uiDesignStyle.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        SpecBadgePill(
            text = when {
                isThermalThrottled -> "COOL GUARD"
                performanceTurboEnabled -> "9.5X TURBO"
                animationProfile == AnimationProfile.TURBO_ZERO -> "ZERO-LAG"
                else -> activeRefreshRateHz?.let { "${it.roundToInt()} HZ" } ?: "MAX HZ"
            },
            accentColor = SignalGreen
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnvironmentStyleBadgesRow(
    uiDesignStyle: UiDesignStyle,
    primaryAccent: Color,
    secondaryAccent: Color
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        when (uiDesignStyle) {
            UiDesignStyle.ONE_UI_9 -> {
                SpecBadgePill("Now Bar Capsule", primaryAccent)
                SpecBadgePill("Squircle Glass", SignalGreen)
                SpecBadgePill("Comfort Header", secondaryAccent)
            }
            UiDesignStyle.IOS_27 -> {
                SpecBadgePill("Dynamic Island", primaryAccent)
                SpecBadgePill("Specular Rim Glass", SignalGreen)
                SpecBadgePill("Spring Physics", secondaryAccent)
            }
            UiDesignStyle.COLOR_OS -> {
                SpecBadgePill("Fluid Cloud", primaryAccent)
                SpecBadgePill("Trinity Engine", SignalGreen)
                SpecBadgePill("Aquamorphic Pebble", secondaryAccent)
            }
            UiDesignStyle.OXYGEN_OS_17 -> {
                SpecBadgePill("Live Alerts", primaryAccent)
                SpecBadgePill("Parallel Processing", SignalGreen)
                SpecBadgePill("HyperBoost 16/17", secondaryAccent)
            }
            UiDesignStyle.STUDIO_OBSIDIAN -> {
                SpecBadgePill("Reference Mastering", primaryAccent)
                SpecBadgePill("Zero Distraction", SignalGreen)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentColorPickerSection(
    selectedAccent: UiAccentColor,
    onSelectAccent: (UiAccentColor) -> Unit
) {
    Column {
        Text(
            "Environment Theme Accent",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            UiAccentColor.entries.forEach { accent ->
                val swatchColor = when (accent) {
                    UiAccentColor.SAPPHIRE_BLUE -> OneUiSapphire
                    UiAccentColor.LIQUID_CYAN -> LiquidCyan
                    UiAccentColor.AQUAMORPHIC_TEAL -> AquamorphicTeal
                    UiAccentColor.NEVER_SETTLE_RED -> NeverSettleRed
                    UiAccentColor.AMBER_STUDIO -> AmberGold
                    UiAccentColor.AURORA_VIOLET -> AuroraViolet
                    UiAccentColor.EMERALD_SIGNAL -> EmeraldMint
                }
                val selected = selectedAccent == accent
                val onClick = remember(accent, onSelectAccent) { { onSelectAccent(accent) } }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClick)
                        .testTag("accent_swatch_${accent.key}"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) Color.White else Color.White.copy(alpha = 0.25f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = accent.label,
                                tint = contrastOnColor(swatchColor),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IconGeometryPickerSection(
    selectedIconStyle: UiIconStyle,
    primaryAccent: Color,
    onSelectIconStyle: (UiIconStyle) -> Unit
) {
    val chipColors = meldFilterChipColors(primaryAccent)
    Column {
        Text(
            "Icon Geometry & Glass Badge Style",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            UiIconStyle.entries.forEach { iconStyle ->
                val onClick = remember(iconStyle, onSelectIconStyle) { { onSelectIconStyle(iconStyle) } }
                val previewShape = when (iconStyle) {
                    UiIconStyle.ONE_UI_SQUIRCLE -> IconSquircleShape
                    UiIconStyle.IOS_LIQUID_CAPSULE -> CircleShape
                    UiIconStyle.AQUAMORPHIC_PEBBLE -> IconPebbleShape
                    UiIconStyle.ADAPTIVE -> IconAdaptiveShape
                }
                FilterChip(
                    selected = selectedIconStyle == iconStyle,
                    onClick = onClick,
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(previewShape)
                                .background(primaryAccent)
                        )
                    },
                    label = { Text(iconStyle.label, style = MaterialTheme.typography.labelSmall) },
                    colors = chipColors,
                    modifier = Modifier.testTag("icon_style_chip_${iconStyle.key}")
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimationProfilePickerSection(
    selectedProfile: AnimationProfile,
    primaryAccent: Color,
    onSelectProfile: (AnimationProfile) -> Unit
) {
    val chipColors = meldFilterChipColors(SignalGreen)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                AppIcons.Speed,
                contentDescription = null,
                tint = primaryAccent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                "Animation & Frame Engine",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnimationProfile.entries.forEach { anim ->
                val onClick = remember(anim, onSelectProfile) { { onSelectProfile(anim) } }
                FilterChip(
                    selected = selectedProfile == anim,
                    onClick = onClick,
                    label = { Text(anim.label, style = MaterialTheme.typography.labelSmall) },
                    colors = chipColors,
                    modifier = Modifier.testTag("animation_chip_${anim.key}")
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = selectedProfile.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LiveIconPreviewRow(
    uiIconStyle: UiIconStyle,
    animationProfile: AnimationProfile,
    primaryAccent: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PreviewRowShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StyledFeatureIconBadge(
                icon = AppIcons.Usb,
                tint = primaryAccent,
                size = 36.dp
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    "Live Icon & Motion Preview",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "${uiIconStyle.label} • ${animationProfile.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(AppIcons.AutoAwesome, contentDescription = null, tint = primaryAccent)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaybackUsbEngineCard(
    globalAllAppsHifiEnabled: Boolean,
    bypassDspInBitPerfect: Boolean,
    dsdOverPcmEnabled: Boolean,
    gaplessPlayback: Boolean,
    pauseOnUsbDetach: Boolean,
    duckOnAudioFocus: Boolean,
    backgroundServiceEnabled: Boolean,
    isBackgroundServiceForeground: Boolean,
    usbBufferPreset: UsbBufferPreset,
    onSetGlobalAllAppsHifi: (Boolean) -> Unit,
    onSetBypassDspInBitPerfect: (Boolean) -> Unit,
    onSetDsdOverPcm: (Boolean) -> Unit,
    onSetGapless: (Boolean) -> Unit,
    onSetPauseOnUsbDetach: (Boolean) -> Unit,
    onSetDuckOnAudioFocus: (Boolean) -> Unit,
    onSetBackgroundService: (Boolean) -> Unit,
    onSetUsbBuffer: (UsbBufferPreset) -> Unit
) {
    StyledFeatureCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("PLAYBACK & USB ENGINE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)

            SettingToggleRow(
                title = "Global All-Apps Hi-Fi Audio DSP",
                subtitle = "Runs system-wide DynamicsProcessing / EQ + anti-clipping limiter across YouTube, YT Music, Samsung Music & all apps.",
                checked = globalAllAppsHifiEnabled,
                onCheckedChange = onSetGlobalAllAppsHifi,
                tag = "setting_global_hifi"
            )

            SettingToggleRow(
                title = "Auto-Bypass Effects in Bit-Perfect",
                subtitle = "Automatically bypasses Global Hi-Fi DSP & RootlessJamesDSP when Bit-Perfect USB routing is active.",
                checked = bypassDspInBitPerfect,
                onCheckedChange = onSetBypassDspInBitPerfect,
                tag = "setting_bypass_dsp"
            )

            SettingToggleRow(
                title = "DSD over PCM (DoP)",
                subtitle = "Encapsulates DSD64/128 streams inside 24-bit/176.4-352.8 kHz PCM frames for DACs.",
                checked = dsdOverPcmEnabled,
                onCheckedChange = onSetDsdOverPcm,
                tag = "setting_dsd_dop"
            )

            SettingToggleRow(
                title = "Gapless Playback",
                subtitle = "Pre-buffers consecutive album tracks for seamless live & classical transitions.",
                checked = gaplessPlayback,
                onCheckedChange = onSetGapless,
                tag = "setting_gapless"
            )

            SettingToggleRow(
                title = "Pause When USB DAC Unplugged",
                subtitle = "Immediately pauses playback if USB-C DAC or headphones disconnect to prevent sudden speaker playback.",
                checked = pauseOnUsbDetach,
                onCheckedChange = onSetPauseOnUsbDetach,
                tag = "setting_pause_usb_detach"
            )

            SettingToggleRow(
                title = "Auto Audio Focus & Ducking",
                subtitle = "Automatically ducks or yields when navigation, calls, YouTube, or other media apps request focus.",
                checked = duckOnAudioFocus,
                onCheckedChange = onSetDuckOnAudioFocus,
                tag = "setting_duck_audio_focus"
            )

            SettingToggleRow(
                title = "Keep USB Extension Active in Background",
                subtitle = if (isBackgroundServiceForeground) {
                    "Foreground Service running • Active in background alongside Meld & RootlessJamesDSP."
                } else {
                    "Starts a persistent foreground service so USB DAC detection & bridge stay live in other music apps."
                },
                checked = backgroundServiceEnabled,
                onCheckedChange = onSetBackgroundService,
                tag = "setting_background_service"
            )

            Column {
                Text(
                    "USB Isochronous Buffer Size",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val bufChipColors = meldFilterChipColors()
                    UsbBufferPreset.entries.forEach { preset ->
                        val onClick = remember(preset, onSetUsbBuffer) { { onSetUsbBuffer(preset) } }
                        FilterChip(
                            selected = usbBufferPreset == preset,
                            onClick = onClick,
                            label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                            colors = bufChipColors
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DisplayPerformanceCard(
    activeRefreshRateHz: Float?,
    isThermalThrottled: Boolean,
    mediaVisualQuality: MediaVisualQuality,
    performanceTurboEnabled: Boolean,
    darkTheme: Boolean,
    dynamicColor: Boolean,
    onSetMediaVisualQuality: (MediaVisualQuality) -> Unit,
    onSetPerformanceTurbo: (Boolean) -> Unit,
    onSetDarkTheme: (Boolean) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit
) {
    StyledFeatureCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("DISPLAY & PERFORMANCE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        "Display Refresh Rate",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Matched dynamically to your phone panel's maximum supported refresh rate (40/60/90/120/144+ Hz).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SpecBadgePill(
                    text = activeRefreshRateHz?.let { "${it.roundToInt()} Hz MAX" } ?: "NATIVE MAX",
                    accentColor = SignalGreen
                )
            }
            Column {
                Text(
                    "Image & Video Quality Cap",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "Hardware-accelerated 720p or 1080p target keeps scrolling & playback instant without lag.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val visualChipColors = meldFilterChipColors()
                    MediaVisualQuality.entries.forEach { quality ->
                        val onClick = remember(quality, onSetMediaVisualQuality) { { onSetMediaVisualQuality(quality) } }
                        FilterChip(
                            selected = mediaVisualQuality == quality,
                            onClick = onClick,
                            label = { Text(quality.label, style = MaterialTheme.typography.labelSmall) },
                            colors = visualChipColors
                        )
                    }
                }
            }
            SettingToggleRow(
                title = "9.5x Performance Turbo & Thermal Cool Guard",
                subtitle = if (isThermalThrottled) {
                    "Thermal Cool Guard engaged automatically • Keeping device cool & UI responsive."
                } else {
                    "Trinity / Parallel Processing engine cuts recompositions, moves flows off UI thread, and prevents heat buildup."
                },
                checked = performanceTurboEnabled,
                onCheckedChange = onSetPerformanceTurbo,
                tag = "setting_performance_turbo"
            )
            SettingToggleRow(
                title = "Dark Mode Environment",
                subtitle = "Deep obsidian/glass surface contrast tuned for low-light listening & OLED efficiency.",
                checked = darkTheme,
                onCheckedChange = onSetDarkTheme,
                tag = "setting_dark_theme"
            )
            SettingToggleRow(
                title = "Material You Dynamic Color",
                subtitle = "Adapts palette from your Android wallpaper (Android 12–16+).",
                checked = dynamicColor,
                onCheckedChange = onSetDynamicColor,
                tag = "setting_dynamic_color"
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    val toggleRowClick = remember(checked, onCheckedChange) { { onCheckedChange(!checked) } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(PreviewRowShape)
            .clickable(onClick = toggleRowClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}
