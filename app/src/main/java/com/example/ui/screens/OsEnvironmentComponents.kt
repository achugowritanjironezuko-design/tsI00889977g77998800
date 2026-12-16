package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AnimationProfile
import com.example.data.model.DacSettings
import com.example.data.model.MediaVisualQuality
import com.example.data.model.SignalPathState
import com.example.data.model.UiDesignStyle
import com.example.data.model.UsbBufferPreset
import com.example.ui.theme.AppIcons
import com.example.ui.theme.AquamorphicTeal
import com.example.ui.theme.LiquidCyan
import com.example.ui.theme.LocalUiCustomization
import com.example.ui.theme.OsCardSurface
import com.example.ui.theme.PrecisionCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextSecondaryDark
import com.example.ui.theme.meldFilterChipColors
import kotlin.math.roundToInt

/**
 * Interactive top OS Live Environment Capsule:
 * - iOS 27: Centered obsidian frosted Dynamic Island with spring Live Activity expansion
 * - ColorOS 16: Dual-droplet Aquamorphic Fluid Cloud with Trinity telemetry
 * - OxygenOS 16: Sharp carbon Live Alerts pill with pulsing dot & command deck
 * - One UI 9: Samsung Now Bar squircle-capsule with expandable Audio HAL quick actions
 * - Studio Reference: Compact crisp mastering telemetry bar
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OsLiveEnvironmentCapsule(
    statusLabel: String,
    rateLabel: String,
    isUsbActive: Boolean,
    isPlaying: Boolean,
    hasActiveTrack: Boolean,
    isBitPerfect: Boolean,
    activeStyle: UiDesignStyle,
    onCycleStyle: () -> Unit,
    onOpenSettings: () -> Unit,
    onTogglePlayPause: () -> Unit = {},
    onToggleBitPerfect: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val ui = LocalUiCustomization.current
    val interaction = remember { MutableInteractionSource() }
    var expanded by rememberSaveable { mutableStateOf(false) }

    val targetAccent = if (isUsbActive) SignalGreen else ui.primaryAccent
    val pillAccent = if (ui.animationProfile == AnimationProfile.TURBO_ZERO || ui.performanceTurboEnabled) {
        targetAccent
    } else {
        val animated by animateColorAsState(targetValue = targetAccent, label = "pillAccent")
        animated
    }

    val capsuleShape = when (activeStyle) {
        UiDesignStyle.IOS_27 -> if (expanded) RoundedCornerShape(30.dp) else CircleShape
        UiDesignStyle.COLOR_OS -> if (expanded) {
            RoundedCornerShape(topStart = 28.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 28.dp)
        } else {
            CircleShape
        }
        UiDesignStyle.OXYGEN_OS_17 -> RoundedCornerShape(16.dp)
        UiDesignStyle.ONE_UI_9 -> RoundedCornerShape(24.dp)
        UiDesignStyle.STUDIO_OBSIDIAN -> RoundedCornerShape(12.dp)
    }

    val capsuleBg = when (activeStyle) {
        UiDesignStyle.IOS_27 -> Color(0xFF04060B).copy(alpha = if (ui.isDarkTheme) 0.92f else 0.94f)
        UiDesignStyle.COLOR_OS -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.80f)
        UiDesignStyle.OXYGEN_OS_17 -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f)
        UiDesignStyle.ONE_UI_9 -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)
        UiDesignStyle.STUDIO_OBSIDIAN -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

    val capsuleContentColor = if (activeStyle == UiDesignStyle.IOS_27) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    val capsuleBorder = remember(activeStyle, ui.isLiquidGlass, pillAccent, expanded) {
        when (activeStyle) {
            UiDesignStyle.IOS_27 -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (expanded) 0.44f else 0.34f),
                    Color.White.copy(alpha = 0.06f),
                    Color.White.copy(alpha = 0.22f)
                )
            )
            UiDesignStyle.COLOR_OS -> Brush.horizontalGradient(
                colors = listOf(
                    AquamorphicTeal.copy(alpha = 0.75f),
                    Color.White.copy(alpha = 0.42f),
                    pillAccent.copy(alpha = 0.55f)
                )
            )
            UiDesignStyle.OXYGEN_OS_17 -> Brush.horizontalGradient(
                colors = listOf(
                    pillAccent.copy(alpha = 0.85f),
                    Color.White.copy(alpha = 0.18f)
                )
            )
            else -> Brush.horizontalGradient(
                colors = listOf(pillAccent.copy(alpha = 0.45f), pillAccent.copy(alpha = 0.22f))
            )
        }
    }

    val animModifier = if (ui.animationProfile == AnimationProfile.TURBO_ZERO) {
        Modifier
    } else {
        Modifier.animateContentSize(
            animationSpec = spring(
                dampingRatio = if (activeStyle == UiDesignStyle.IOS_27) {
                    Spring.DampingRatioMediumBouncy
                } else {
                    Spring.DampingRatioNoBouncy
                },
                stiffness = Spring.StiffnessMedium
            )
        )
    }

    val isDynamicIslandCompact = activeStyle == UiDesignStyle.IOS_27 && !expanded

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (isDynamicIslandCompact) 22.dp else 14.dp,
                vertical = 6.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        val mainRow: @Composable () -> Unit = {
            Surface(
                onClick = { expanded = !expanded },
                interactionSource = interaction,
                shape = capsuleShape,
                color = capsuleBg,
                contentColor = capsuleContentColor,
                tonalElevation = if (activeStyle == UiDesignStyle.IOS_27) 0.dp else 3.dp,
                shadowElevation = 0.dp,
                modifier = Modifier
                    .then(if (isDynamicIslandCompact) Modifier.widthIn(min = 240.dp, max = 380.dp) else Modifier.fillMaxWidth())
                    .pressBounce(interaction, ui.animationProfile)
                    .border(
                        width = if (activeStyle == UiDesignStyle.IOS_27) 0.8.dp else 1.dp,
                        brush = capsuleBorder,
                        shape = capsuleShape
                    )
                    .testTag("dynamic_environment_pill")
            ) {
                Column(
                    modifier = animModifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(if (activeStyle == UiDesignStyle.OXYGEN_OS_17) RoundedCornerShape(8.dp) else CircleShape)
                                    .background(pillAccent.copy(alpha = 0.22f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isPlaying) {
                                    LiveSpectrumGlyph(isActive = true, color = pillAccent)
                                } else {
                                    Icon(
                                        imageVector = if (isUsbActive) AppIcons.Usb else AppIcons.AutoAwesome,
                                        contentDescription = null,
                                        tint = pillAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            val osPillTitle = when (activeStyle) {
                                UiDesignStyle.ONE_UI_9 -> "Now Bar • $statusLabel"
                                UiDesignStyle.IOS_27 -> if (expanded) "Dynamic Island • $statusLabel" else statusLabel
                                UiDesignStyle.COLOR_OS -> "Fluid Cloud • $statusLabel"
                                UiDesignStyle.OXYGEN_OS_17 -> "Live Alerts • $statusLabel"
                                UiDesignStyle.STUDIO_OBSIDIAN -> statusLabel
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = osPillTitle,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = capsuleContentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = rateLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = pillAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        if (activeStyle != UiDesignStyle.COLOR_OS) {
                            val badgeBg = if (activeStyle == UiDesignStyle.IOS_27) {
                                Color.White.copy(alpha = 0.10f)
                            } else {
                                ui.primaryAccent.copy(alpha = 0.20f)
                            }
                            val badgeStroke = if (activeStyle == UiDesignStyle.IOS_27) {
                                Color.White.copy(alpha = 0.34f)
                            } else {
                                ui.primaryAccent.copy(alpha = 0.45f)
                            }
                            Surface(
                                onClick = onCycleStyle,
                                shape = if (activeStyle == UiDesignStyle.OXYGEN_OS_17) RoundedCornerShape(8.dp) else CircleShape,
                                color = badgeBg,
                                contentColor = if (activeStyle == UiDesignStyle.IOS_27) Color.White else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .border(
                                        0.75.dp,
                                        badgeStroke,
                                        if (activeStyle == UiDesignStyle.OXYGEN_OS_17) RoundedCornerShape(8.dp) else CircleShape
                                    )
                                    .testTag("quick_cycle_env_mode_button")
                            ) {
                                Text(
                                    text = when (activeStyle) {
                                        UiDesignStyle.ONE_UI_9 -> "One UI 9"
                                        UiDesignStyle.IOS_27 -> "iOS 27 Glass"
                                        UiDesignStyle.COLOR_OS -> "ColorOS 16"
                                        UiDesignStyle.OXYGEN_OS_17 -> "Oxygen 16"
                                        UiDesignStyle.STUDIO_OBSIDIAN -> "Studio"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (activeStyle == UiDesignStyle.IOS_27) Color.White else ui.primaryAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (expanded) {
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (hasActiveTrack) {
                                CapsuleActionChip(
                                    label = if (isPlaying) "Pause" else "Play",
                                    icon = if (isPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow,
                                    accent = pillAccent,
                                    darkSurface = activeStyle == UiDesignStyle.IOS_27,
                                    onClick = onTogglePlayPause
                                )
                            }
                            CapsuleActionChip(
                                label = if (isBitPerfect) "Bit-Perfect ON" else "Bit-Perfect",
                                icon = AppIcons.HighQuality,
                                accent = if (isBitPerfect) SignalGreen else ui.primaryAccent,
                                darkSurface = activeStyle == UiDesignStyle.IOS_27,
                                selected = isBitPerfect,
                                onClick = { onToggleBitPerfect(!isBitPerfect) }
                            )
                            CapsuleActionChip(
                                label = "Engine Studio",
                                icon = AppIcons.Tune,
                                accent = ui.secondaryAccent,
                                darkSurface = activeStyle == UiDesignStyle.IOS_27,
                                onClick = {
                                    expanded = false
                                    onOpenSettings()
                                }
                            )
                        }
                    }
                }
            }
        }

        if (activeStyle == UiDesignStyle.COLOR_OS) {
            // ColorOS 16 dual-droplet Fluid Cloud layout
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    mainRow()
                }
                Surface(
                    onClick = onCycleStyle,
                    shape = RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 12.dp,
                        bottomStart = 12.dp,
                        bottomEnd = 20.dp
                    ),
                    color = AquamorphicTeal.copy(alpha = 0.22f),
                    contentColor = AquamorphicTeal,
                    modifier = Modifier
                        .border(
                            1.dp,
                            AquamorphicTeal.copy(alpha = 0.60f),
                            RoundedCornerShape(
                                topStart = 20.dp,
                                topEnd = 12.dp,
                                bottomStart = 12.dp,
                                bottomEnd = 20.dp
                            )
                        )
                        .testTag("quick_cycle_env_mode_button")
                ) {
                    Text(
                        text = "ColorOS 16",
                        style = MaterialTheme.typography.labelSmall,
                        color = AquamorphicTeal,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
                    )
                }
            }
        } else {
            mainRow()
        }
    }
}

@Composable
private fun CapsuleActionChip(
    label: String,
    icon: ImageVector,
    accent: Color,
    darkSurface: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val bg = if (selected) accent.copy(alpha = 0.24f) else {
        if (darkSurface) Color.White.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }
    val fg = if (selected) accent else if (darkSurface) Color.White else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = bg,
        contentColor = fg,
        modifier = Modifier
            .heightIn(min = 36.dp)
            .border(1.dp, accent.copy(alpha = if (selected) 0.7f else 0.32f), CircleShape)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/**
 * Authentic interactive OS feature panel shown inside Engine Settings & quick OS views.
 * Every control is wired cleanly to real app hardware/DSP/display state (zero mock buttons).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OsNativeFeaturesPanel(
    dacSettings: DacSettings,
    signalPath: SignalPathState,
    activeRefreshRateHz: Float?,
    isThermalThrottled: Boolean,
    onSetBitPerfect: (Boolean) -> Unit,
    onSetAllAppsUsbBridge: (Boolean) -> Unit,
    onSetBackgroundService: (Boolean) -> Unit,
    onSetGapless: (Boolean) -> Unit,
    onSetUsbBuffer: (UsbBufferPreset) -> Unit,
    onSetMediaVisualQuality: (MediaVisualQuality) -> Unit,
    onSetDarkTheme: (Boolean) -> Unit,
    onSetDynamicPillEnabled: (Boolean) -> Unit,
    onSetLiquidGlassEffectsEnabled: (Boolean) -> Unit,
    onSetOneUiViewingHeaderEnabled: (Boolean) -> Unit,
    onSetPerformanceTurbo: (Boolean) -> Unit,
    onOpenSystemEffects: () -> Unit = {}
) {
    val ui = LocalUiCustomization.current
    val hzLabel = activeRefreshRateHz?.let { "${it.roundToInt()} Hz" } ?: "Native Max"
    when (dacSettings.uiDesignStyle) {
        UiDesignStyle.IOS_27 -> {
            OsCardSurface(accentColor = ui.primaryAccent) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "iOS 27 CONTROL CENTER",
                                style = MaterialTheme.typography.labelMedium,
                                color = ui.primaryAccent
                            )
                            Text(
                                "Liquid Glass Refraction & Live Audio",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        SpecBadgePill(hzLabel, SignalGreen)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ControlCenterGlassTile(
                            title = "Liquid Glass",
                            subtitle = if (dacSettings.liquidGlassEffectsEnabled) "Optical Blur ON" else "Standard Tint",
                            icon = AppIcons.AutoAwesome,
                            active = dacSettings.liquidGlassEffectsEnabled,
                            accent = ui.primaryAccent,
                            onClick = { onSetLiquidGlassEffectsEnabled(!dacSettings.liquidGlassEffectsEnabled) },
                            modifier = Modifier.weight(1f),
                            tag = "ios_tile_liquid_glass"
                        )
                        ControlCenterGlassTile(
                            title = "Dynamic Island",
                            subtitle = if (dacSettings.dynamicPillEnabled) "Live Activity ON" else "Hidden",
                            icon = AppIcons.GraphicEq,
                            active = dacSettings.dynamicPillEnabled,
                            accent = ui.secondaryAccent,
                            onClick = { onSetDynamicPillEnabled(!dacSettings.dynamicPillEnabled) },
                            modifier = Modifier.weight(1f),
                            tag = "ios_tile_dynamic_island"
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ControlCenterGlassTile(
                            title = "Bit-Perfect",
                            subtitle = if (dacSettings.bitPerfectMode) "Direct USB HAL" else "Shared Mixer",
                            icon = AppIcons.HighQuality,
                            active = dacSettings.bitPerfectMode,
                            accent = SignalGreen,
                            onClick = { onSetBitPerfect(!dacSettings.bitPerfectMode) },
                            modifier = Modifier.weight(1f),
                            tag = "ios_tile_bit_perfect"
                        )
                        ControlCenterGlassTile(
                            title = if (dacSettings.darkTheme) "Midnight Glass" else "Frosted Light",
                            subtitle = "Specular Theme",
                            icon = AppIcons.Tune,
                            active = dacSettings.darkTheme,
                            accent = ui.primaryAccent,
                            onClick = { onSetDarkTheme(!dacSettings.darkTheme) },
                            modifier = Modifier.weight(1f),
                            tag = "ios_tile_dark_light"
                        )
                    }
                }
            }
        }

        UiDesignStyle.COLOR_OS -> {
            OsCardSurface(accentColor = AquamorphicTeal) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "COLOROS 16 • TRINITY ENGINE",
                                style = MaterialTheme.typography.labelMedium,
                                color = AquamorphicTeal
                            )
                            Text(
                                "Aquamorphic Mist & Audio Memory Lock",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        SpecBadgePill(
                            text = if (isThermalThrottled) "COOLING" else "TRINITY $hzLabel",
                            accentColor = SignalGreen
                        )
                    }

                    NativeFeatureSwitchRow(
                        title = "Trinity Engine Compute Lock",
                        subtitle = "Coalesces UI writes and offloads playback flows for butter-smooth scrolling.",
                        checked = dacSettings.performanceTurboEnabled,
                        onCheckedChange = onSetPerformanceTurbo,
                        tag = "coloros_trinity_switch"
                    )
                    NativeFeatureSwitchRow(
                        title = "Fluid Cloud Live Capsule",
                        subtitle = "Dual-droplet floating audio & USB DAC status cloud at the top.",
                        checked = dacSettings.dynamicPillEnabled,
                        onCheckedChange = onSetDynamicPillEnabled,
                        tag = "coloros_fluid_cloud_switch"
                    )
                    NativeFeatureSwitchRow(
                        title = "Aquamorphic Mist & Background Bridge",
                        subtitle = "Keeps shared USB HAL + RootlessJamesDSP live across all ColorOS music apps.",
                        checked = dacSettings.backgroundServiceEnabled,
                        onCheckedChange = onSetBackgroundService,
                        tag = "coloros_bridge_switch"
                    )

                    Text(
                        "Trinity Audio Memory Buffer",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        UsbBufferPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = dacSettings.usbBufferPreset == preset,
                                onClick = { onSetUsbBuffer(preset) },
                                label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                                colors = meldFilterChipColors(AquamorphicTeal)
                            )
                        }
                    }

                    Text(
                        "Aquamorphic Media Visual Resolution",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MediaVisualQuality.entries.forEach { q ->
                            FilterChip(
                                selected = dacSettings.mediaVisualQuality == q,
                                onClick = { onSetMediaVisualQuality(q) },
                                label = { Text(q.badge, style = MaterialTheme.typography.labelSmall) },
                                colors = meldFilterChipColors(AquamorphicTeal)
                            )
                        }
                    }
                }
            }
        }

        UiDesignStyle.OXYGEN_OS_17 -> {
            OsCardSurface(accentColor = ui.primaryAccent) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "OXYGENOS 16 // PARALLEL & HYPERBOOST",
                                style = MaterialTheme.typography.labelMedium,
                                color = ui.primaryAccent
                            )
                            Text(
                                "Flux Precision Audio & Parallel Engine",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        SpecBadgePill(
                            text = if (isThermalThrottled) "THERMAL GUARD" else "FLUX $hzLabel",
                            accentColor = ui.primaryAccent
                        )
                    }

                    // OxygenOS 16 Flux Split Telemetry Grid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FluxMetricTile(
                            label = "CLOCK",
                            value = formatKhz(signalPath.negotiatedSampleRateHz),
                            accent = PrecisionCyan,
                            modifier = Modifier.weight(1f)
                        )
                        FluxMetricTile(
                            label = "BUFFER",
                            value = "${dacSettings.usbBufferPreset.ms} ms",
                            accent = ui.primaryAccent,
                            modifier = Modifier.weight(1f)
                        )
                        FluxMetricTile(
                            label = "FRAME",
                            value = hzLabel,
                            accent = SignalGreen,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    NativeFeatureSwitchRow(
                        title = "Parallel Processing Pipeline",
                        subtitle = "Runs UI compositing & background USB HAL monitoring in parallel with zero audio stall.",
                        checked = dacSettings.performanceTurboEnabled && dacSettings.backgroundServiceEnabled,
                        onCheckedChange = { enabled ->
                            onSetPerformanceTurbo(enabled)
                            onSetBackgroundService(enabled)
                        },
                        tag = "oxygen_parallel_switch"
                    )
                    NativeFeatureSwitchRow(
                        title = "Live Alerts Split Pill",
                        subtitle = "Top split-telemetry pill with 1-tap Bit-Perfect & playback command deck.",
                        checked = dacSettings.dynamicPillEnabled,
                        onCheckedChange = onSetDynamicPillEnabled,
                        tag = "oxygen_live_alerts_switch"
                    )
                    NativeFeatureSwitchRow(
                        title = "HyperBoost Zero-Delay Gapless",
                        subtitle = "Pre-queues consecutive lossless tracks and locks minimal isochronous jitter.",
                        checked = dacSettings.gaplessPlayback,
                        onCheckedChange = onSetGapless,
                        tag = "oxygen_hyperboost_gapless"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = dacSettings.usbBufferPreset == UsbBufferPreset.LOW_LATENCY,
                            onClick = { onSetUsbBuffer(UsbBufferPreset.LOW_LATENCY) },
                            label = { Text("16 ms Pro-Low", style = MaterialTheme.typography.labelSmall) },
                            colors = meldFilterChipColors(ui.primaryAccent)
                        )
                        FilterChip(
                            selected = dacSettings.bitPerfectMode,
                            onClick = { onSetBitPerfect(!dacSettings.bitPerfectMode) },
                            label = { Text("Bit-Perfect Direct", style = MaterialTheme.typography.labelSmall) },
                            colors = meldFilterChipColors(SignalGreen)
                        )
                    }
                }
            }
        }

        UiDesignStyle.ONE_UI_9 -> {
            OsCardSurface(accentColor = ui.primaryAccent) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "ONE UI 9 • COMFORT & SOUNDASSISTANT",
                                style = MaterialTheme.typography.labelMedium,
                                color = ui.primaryAccent
                            )
                            Text(
                                "Samsung Viewing Split & Audio Bridge",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        SpecBadgePill(hzLabel, SignalGreen)
                    }

                    NativeFeatureSwitchRow(
                        title = "One UI 9 Comfort Viewing Header",
                        subtitle = "Expands top display area so buttons sit cleanly in one-handed thumb reach.",
                        checked = dacSettings.oneUiViewingHeaderEnabled,
                        onCheckedChange = onSetOneUiViewingHeaderEnabled,
                        tag = "oneui_comfort_header_switch"
                    )
                    NativeFeatureSwitchRow(
                        title = "Now Bar Live Audio Pill",
                        subtitle = "Shows expandable Samsung Now Bar capsule with live kHz & USB DAC status.",
                        checked = dacSettings.dynamicPillEnabled,
                        onCheckedChange = onSetDynamicPillEnabled,
                        tag = "oneui_now_bar_switch"
                    )
                    NativeFeatureSwitchRow(
                        title = "Separate App Sound & Shared USB Bridge",
                        subtitle = "Keeps Samsung Music, Meld & RootlessJamesDSP sharing USB DAC output.",
                        checked = dacSettings.allAppsUsbBridgeEnabled,
                        onCheckedChange = onSetAllAppsUsbBridge,
                        tag = "oneui_sound_assistant_switch"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Adaptive $hzLabel & System Audio Effects",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onOpenSystemEffects,
                            colors = ButtonDefaults.textButtonColors(contentColor = ui.primaryAccent)
                        ) {
                            Text("Open Effects")
                        }
                    }
                }
            }
        }

        UiDesignStyle.STUDIO_OBSIDIAN -> Unit
    }
}

@Composable
private fun ControlCenterGlassTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier
) {
    val ui = LocalUiCustomization.current
    val tileShape = RoundedCornerShape(22.dp)
    val bg = when {
        ui.isDarkTheme && active -> Color.White.copy(alpha = 0.14f)
        ui.isDarkTheme -> Color(0xFF0A101D).copy(alpha = 0.44f)
        active -> accent.copy(alpha = 0.20f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    }
    val borderBrush = remember(active, accent) {
        Brush.linearGradient(
            colors = listOf(
                if (active) Color.White.copy(alpha = 0.46f) else Color.White.copy(alpha = 0.26f),
                Color.White.copy(alpha = 0.06f),
                if (active) accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.16f)
            )
        )
    }
    val tileFg = if (ui.isDarkTheme) Color.White else MaterialTheme.colorScheme.onSurface
    val tileSubFg = if (ui.isDarkTheme) TextSecondaryDark else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = tileShape,
        color = bg,
        contentColor = tileFg,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .heightIn(min = 78.dp)
            .border(0.75.dp, borderBrush, tileShape)
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (active) Color.White else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(17.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) accent else Color.White.copy(alpha = 0.28f)
                        )
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = tileFg,
                    maxLines = 1
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = tileSubFg,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun FluxMetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val ui = LocalUiCustomization.current
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                if (ui.isDarkTheme) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            )
            .border(1.dp, accent.copy(alpha = 0.48f), shape)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = accent)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (ui.isDarkTheme) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

@Composable
private fun NativeFeatureSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    val toggle = remember(checked, onCheckedChange) { { onCheckedChange(!checked) } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = toggle)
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
