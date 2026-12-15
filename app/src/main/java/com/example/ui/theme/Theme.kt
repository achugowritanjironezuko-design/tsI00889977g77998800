package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.AnimationProfile
import com.example.data.model.UiAccentColor
import com.example.data.model.UiDesignStyle
import com.example.data.model.UiIconStyle

@Immutable
data class UiCustomizationConfig(
    val designStyle: UiDesignStyle = UiDesignStyle.ONE_UI_9,
    val accentColor: UiAccentColor = UiAccentColor.SAPPHIRE_BLUE,
    val iconStyle: UiIconStyle = UiIconStyle.ONE_UI_SQUIRCLE,
    val animationProfile: AnimationProfile = AnimationProfile.FLUID_120HZ,
    val isDarkTheme: Boolean = true,
    val dynamicPillEnabled: Boolean = true,
    val liquidGlassEffectsEnabled: Boolean = true,
    val oneUiViewingHeaderEnabled: Boolean = true,
    val performanceTurboEnabled: Boolean = true,
    val cardCornerRadius: Dp = 28.dp,
    val innerCornerRadius: Dp = 20.dp,
    val dockCornerRadius: Dp = 30.dp,
    val glassBorderAlpha: Float = 0.36f,
    val isLiquidGlass: Boolean = false,
    val isOneUi9: Boolean = true,
    val isColorOs: Boolean = false,
    val isOxygenOs17: Boolean = false,
    val primaryAccent: Color = OneUiSapphire,
    val secondaryAccent: Color = LiquidCyan
) {
    val cardShape: Shape = when (designStyle) {
        UiDesignStyle.COLOR_OS -> RoundedCornerShape(
            topStart = 28.dp,
            topEnd = 20.dp,
            bottomStart = 20.dp,
            bottomEnd = 28.dp
        )
        else -> RoundedCornerShape(cardCornerRadius)
    }
    val innerShape: Shape = RoundedCornerShape(innerCornerRadius)
    val dockShape: Shape = RoundedCornerShape(dockCornerRadius)
    val badgeShape: Shape = when (designStyle) {
        UiDesignStyle.ONE_UI_9 -> RoundedCornerShape(10.dp)
        UiDesignStyle.IOS_27 -> RoundedCornerShape(50)
        UiDesignStyle.COLOR_OS -> RoundedCornerShape(
            topStart = 12.dp,
            topEnd = 6.dp,
            bottomStart = 6.dp,
            bottomEnd = 12.dp
        )
        UiDesignStyle.OXYGEN_OS_17 -> RoundedCornerShape(4.dp)
        UiDesignStyle.STUDIO_OBSIDIAN -> RoundedCornerShape(6.dp)
    }
    val iconContainerShape: Shape = when (iconStyle) {
        UiIconStyle.ONE_UI_SQUIRCLE -> RoundedCornerShape(percent = 36)
        UiIconStyle.IOS_LIQUID_CAPSULE -> RoundedCornerShape(percent = 50)
        UiIconStyle.AQUAMORPHIC_PEBBLE -> RoundedCornerShape(
            topStartPercent = 44,
            topEndPercent = 24,
            bottomStartPercent = 24,
            bottomEndPercent = 44
        )
        UiIconStyle.ADAPTIVE -> RoundedCornerShape(10.dp)
    }
}

val LocalUiCustomization = staticCompositionLocalOf { UiCustomizationConfig() }

private fun resolveAccents(accentColor: UiAccentColor, darkTheme: Boolean): Pair<Color, Color> =
    when (accentColor) {
        UiAccentColor.SAPPHIRE_BLUE -> if (darkTheme) OneUiSapphire to LiquidCyan else OneUiSapphireDark to LiquidCyanDark
        UiAccentColor.LIQUID_CYAN -> if (darkTheme) LiquidCyan to OneUiSapphire else LiquidCyanDark to OneUiSapphireDark
        UiAccentColor.AQUAMORPHIC_TEAL -> if (darkTheme) AquamorphicTeal to LiquidCyan else AquamorphicTealDark to LiquidCyanDark
        UiAccentColor.NEVER_SETTLE_RED -> if (darkTheme) NeverSettleRed to PrecisionCyan else NeverSettleRedDark to CyanDark
        UiAccentColor.AMBER_STUDIO -> if (darkTheme) AmberGold to PrecisionCyan else AmberDark to CyanDark
        UiAccentColor.AURORA_VIOLET -> if (darkTheme) AuroraViolet to LiquidCyan else AuroraVioletDark to CyanDark
        UiAccentColor.EMERALD_SIGNAL -> if (darkTheme) EmeraldMint to PrecisionCyan else EmeraldMintDark to CyanDark
    }

private fun buildStyledColorScheme(
    designStyle: UiDesignStyle,
    accentColor: UiAccentColor,
    darkTheme: Boolean
): ColorScheme {
    val (primary, secondary) = resolveAccents(accentColor, darkTheme)
    val tertiary = when (accentColor) {
        UiAccentColor.AURORA_VIOLET -> EmeraldMint
        UiAccentColor.EMERALD_SIGNAL -> AuroraViolet
        UiAccentColor.AQUAMORPHIC_TEAL -> OneUiSapphire
        UiAccentColor.NEVER_SETTLE_RED -> AmberGold
        else -> StudioViolet
    }
    return if (darkTheme) {
        when (designStyle) {
            UiDesignStyle.ONE_UI_9 -> darkColorScheme(
                primary = primary,
                onPrimary = OneUiDarkBg,
                primaryContainer = primary.copy(alpha = 0.18f),
                onPrimaryContainer = primary,
                secondary = secondary,
                onSecondary = OneUiDarkBg,
                secondaryContainer = secondary.copy(alpha = 0.18f),
                onSecondaryContainer = secondary,
                tertiary = tertiary,
                onTertiary = OneUiDarkBg,
                tertiaryContainer = tertiary.copy(alpha = 0.18f),
                onTertiaryContainer = tertiary,
                background = OneUiDarkBg,
                onBackground = TextPrimaryDark,
                surface = OneUiDarkSurface,
                onSurface = TextPrimaryDark,
                surfaceVariant = OneUiDarkSurfaceVariant,
                onSurfaceVariant = TextSecondaryDark,
                surfaceContainerHigh = OneUiDarkSurfaceHigh,
                outline = OneUiDarkOutline,
                outlineVariant = OneUiDarkOutline.copy(alpha = 0.58f),
                error = SignalRed,
                onError = OneUiDarkBg
            )
            UiDesignStyle.IOS_27 -> darkColorScheme(
                primary = primary,
                onPrimary = IosGlassDarkBg,
                primaryContainer = primary.copy(alpha = 0.22f),
                onPrimaryContainer = primary,
                secondary = secondary,
                onSecondary = IosGlassDarkBg,
                secondaryContainer = secondary.copy(alpha = 0.2f),
                onSecondaryContainer = secondary,
                tertiary = tertiary,
                onTertiary = IosGlassDarkBg,
                tertiaryContainer = tertiary.copy(alpha = 0.2f),
                onTertiaryContainer = tertiary,
                background = IosGlassDarkBg,
                onBackground = TextPrimaryDark,
                surface = IosGlassDarkSurface,
                onSurface = TextPrimaryDark,
                surfaceVariant = IosGlassDarkSurfaceVariant,
                onSurfaceVariant = TextSecondaryDark,
                surfaceContainerHigh = IosGlassDarkSurfaceHigh,
                outline = IosGlassDarkOutline,
                outlineVariant = Color.White.copy(alpha = 0.16f),
                error = SignalRed,
                onError = IosGlassDarkBg
            )
            UiDesignStyle.COLOR_OS -> darkColorScheme(
                primary = primary,
                onPrimary = ColorOsDarkBg,
                primaryContainer = primary.copy(alpha = 0.2f),
                onPrimaryContainer = primary,
                secondary = secondary,
                onSecondary = ColorOsDarkBg,
                secondaryContainer = secondary.copy(alpha = 0.18f),
                onSecondaryContainer = secondary,
                tertiary = tertiary,
                onTertiary = ColorOsDarkBg,
                tertiaryContainer = tertiary.copy(alpha = 0.18f),
                onTertiaryContainer = tertiary,
                background = ColorOsDarkBg,
                onBackground = TextPrimaryDark,
                surface = ColorOsDarkSurface,
                onSurface = TextPrimaryDark,
                surfaceVariant = ColorOsDarkSurfaceVariant,
                onSurfaceVariant = TextSecondaryDark,
                surfaceContainerHigh = ColorOsDarkSurfaceHigh,
                outline = ColorOsDarkOutline,
                outlineVariant = primary.copy(alpha = 0.24f),
                error = SignalRed,
                onError = ColorOsDarkBg
            )
            UiDesignStyle.OXYGEN_OS_17 -> darkColorScheme(
                primary = primary,
                onPrimary = OxygenDarkBg,
                primaryContainer = primary.copy(alpha = 0.2f),
                onPrimaryContainer = primary,
                secondary = secondary,
                onSecondary = OxygenDarkBg,
                secondaryContainer = secondary.copy(alpha = 0.18f),
                onSecondaryContainer = secondary,
                tertiary = tertiary,
                onTertiary = OxygenDarkBg,
                tertiaryContainer = tertiary.copy(alpha = 0.18f),
                onTertiaryContainer = tertiary,
                background = OxygenDarkBg,
                onBackground = TextPrimaryDark,
                surface = OxygenDarkSurface,
                onSurface = TextPrimaryDark,
                surfaceVariant = OxygenDarkSurfaceVariant,
                onSurfaceVariant = TextSecondaryDark,
                surfaceContainerHigh = OxygenDarkSurfaceHigh,
                outline = OxygenDarkOutline,
                outlineVariant = OxygenDarkOutline.copy(alpha = 0.65f),
                error = SignalRed,
                onError = OxygenDarkBg
            )
            UiDesignStyle.STUDIO_OBSIDIAN -> darkColorScheme(
                primary = primary,
                onPrimary = ObsidianBg,
                primaryContainer = primary.copy(alpha = 0.18f),
                onPrimaryContainer = primary,
                secondary = secondary,
                onSecondary = ObsidianBg,
                secondaryContainer = secondary.copy(alpha = 0.18f),
                onSecondaryContainer = secondary,
                tertiary = tertiary,
                onTertiary = ObsidianBg,
                tertiaryContainer = tertiary.copy(alpha = 0.18f),
                onTertiaryContainer = tertiary,
                background = ObsidianBg,
                onBackground = TextPrimaryDark,
                surface = ObsidianSurface,
                onSurface = TextPrimaryDark,
                surfaceVariant = ObsidianSurfaceVariant,
                onSurfaceVariant = TextSecondaryDark,
                surfaceContainerHigh = ObsidianSurfaceHigh,
                outline = ObsidianOutline,
                outlineVariant = ObsidianOutline.copy(alpha = 0.55f),
                error = SignalRed,
                onError = ObsidianBg
            )
        }
    } else {
        when (designStyle) {
            UiDesignStyle.ONE_UI_9 -> lightColorScheme(
                primary = primary,
                onPrimary = OneUiLightSurface,
                primaryContainer = primary.copy(alpha = 0.15f),
                onPrimaryContainer = primary,
                secondary = secondary,
                onSecondary = OneUiLightSurface,
                secondaryContainer = secondary.copy(alpha = 0.15f),
                onSecondaryContainer = secondary,
                tertiary = VioletDark,
                onTertiary = OneUiLightSurface,
                tertiaryContainer = VioletDark.copy(alpha = 0.14f),
                onTertiaryContainer = VioletDark,
                background = OneUiLightBg,
                onBackground = TextPrimaryLight,
                surface = OneUiLightSurface,
                onSurface = TextPrimaryLight,
                surfaceVariant = OneUiLightSurfaceVariant,
                onSurfaceVariant = TextSecondaryLight,
                surfaceContainerHigh = OneUiLightSurfaceHigh,
                outline = OneUiLightOutline,
                outlineVariant = OneUiLightOutline.copy(alpha = 0.65f),
                error = SignalRed,
                onError = OneUiLightSurface
            )
            UiDesignStyle.IOS_27 -> lightColorScheme(
                primary = primary,
                onPrimary = IosGlassLightSurface,
                primaryContainer = primary.copy(alpha = 0.16f),
                onPrimaryContainer = primary,
                secondary = secondary,
                onSecondary = IosGlassLightSurface,
                secondaryContainer = secondary.copy(alpha = 0.16f),
                onSecondaryContainer = secondary,
                tertiary = VioletDark,
                onTertiary = IosGlassLightSurface,
                tertiaryContainer = VioletDark.copy(alpha = 0.14f),
                onTertiaryContainer = VioletDark,
                background = IosGlassLightBg,
                onBackground = TextPrimaryLight,
                surface = IosGlassLightSurface,
                onSurface = TextPrimaryLight,
                surfaceVariant = IosGlassLightSurfaceVariant,
                onSurfaceVariant = TextSecondaryLight,
                surfaceContainerHigh = IosGlassLightSurfaceHigh,
                outline = IosGlassLightOutline,
                outlineVariant = Color.White.copy(alpha = 0.72f),
                error = SignalRed,
                onError = IosGlassLightSurface
            )
            UiDesignStyle.COLOR_OS -> lightColorScheme(
                primary = primary,
                onPrimary = ColorOsLightSurface,
                primaryContainer = primary.copy(alpha = 0.16f),
                onPrimaryContainer = primary,
                secondary = secondary,
                onSecondary = ColorOsLightSurface,
                secondaryContainer = secondary.copy(alpha = 0.15f),
                onSecondaryContainer = secondary,
                tertiary = VioletDark,
                onTertiary = ColorOsLightSurface,
                tertiaryContainer = VioletDark.copy(alpha = 0.14f),
                onTertiaryContainer = VioletDark,
                background = ColorOsLightBg,
                onBackground = TextPrimaryLight,
                surface = ColorOsLightSurface,
                onSurface = TextPrimaryLight,
                surfaceVariant = ColorOsLightSurfaceVariant,
                onSurfaceVariant = TextSecondaryLight,
                surfaceContainerHigh = ColorOsLightSurfaceHigh,
                outline = ColorOsLightOutline,
                outlineVariant = ColorOsLightOutline.copy(alpha = 0.7f),
                error = SignalRed,
                onError = ColorOsLightSurface
            )
            UiDesignStyle.OXYGEN_OS_17 -> lightColorScheme(
                primary = primary,
                onPrimary = OxygenLightSurface,
                primaryContainer = primary.copy(alpha = 0.16f),
                onPrimaryContainer = primary,
                secondary = secondary,
                onSecondary = OxygenLightSurface,
                secondaryContainer = secondary.copy(alpha = 0.16f),
                onSecondaryContainer = secondary,
                tertiary = VioletDark,
                onTertiary = OxygenLightSurface,
                tertiaryContainer = VioletDark.copy(alpha = 0.14f),
                onTertiaryContainer = VioletDark,
                background = OxygenLightBg,
                onBackground = TextPrimaryLight,
                surface = OxygenLightSurface,
                onSurface = TextPrimaryLight,
                surfaceVariant = OxygenLightSurfaceVariant,
                onSurfaceVariant = TextSecondaryLight,
                surfaceContainerHigh = OxygenLightSurfaceHigh,
                outline = OxygenLightOutline,
                outlineVariant = OxygenLightOutline.copy(alpha = 0.7f),
                error = SignalRed,
                onError = OxygenLightSurface
            )
            UiDesignStyle.STUDIO_OBSIDIAN -> lightColorScheme(
                primary = primary,
                onPrimary = ParchmentSurface,
                primaryContainer = primary.copy(alpha = 0.18f),
                onPrimaryContainer = primary,
                secondary = secondary,
                onSecondary = ParchmentSurface,
                secondaryContainer = secondary.copy(alpha = 0.16f),
                onSecondaryContainer = secondary,
                tertiary = VioletDark,
                onTertiary = ParchmentSurface,
                tertiaryContainer = StudioViolet.copy(alpha = 0.16f),
                onTertiaryContainer = VioletDark,
                background = ParchmentBg,
                onBackground = TextPrimaryLight,
                surface = ParchmentSurface,
                onSurface = TextPrimaryLight,
                surfaceVariant = ParchmentSurfaceVariant,
                onSurfaceVariant = TextSecondaryLight,
                surfaceContainerHigh = ParchmentSurfaceHigh,
                outline = ParchmentOutline,
                outlineVariant = ParchmentOutline.copy(alpha = 0.6f),
                error = SignalRed,
                onError = ParchmentSurface
            )
        }
    }
}

val MeldShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun MeldAudioTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    uiDesignStyle: UiDesignStyle = UiDesignStyle.ONE_UI_9,
    uiAccentColor: UiAccentColor = UiAccentColor.SAPPHIRE_BLUE,
    uiIconStyle: UiIconStyle = UiIconStyle.ONE_UI_SQUIRCLE,
    animationProfile: AnimationProfile = AnimationProfile.FLUID_120HZ,
    dynamicPillEnabled: Boolean = true,
    liquidGlassEffectsEnabled: Boolean = true,
    oneUiViewingHeaderEnabled: Boolean = true,
    performanceTurboEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = remember(darkTheme, dynamicColor, uiDesignStyle, uiAccentColor, context) {
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            else -> buildStyledColorScheme(uiDesignStyle, uiAccentColor, darkTheme)
        }
    }

    val (primaryAccent, secondaryAccent) = remember(uiAccentColor, darkTheme) {
        resolveAccents(uiAccentColor, darkTheme)
    }
    val shapes = remember(uiDesignStyle) {
        when (uiDesignStyle) {
            UiDesignStyle.ONE_UI_9 -> Shapes(
                extraSmall = RoundedCornerShape(10.dp),
                small = RoundedCornerShape(16.dp),
                medium = RoundedCornerShape(26.dp),
                large = RoundedCornerShape(28.dp),
                extraLarge = RoundedCornerShape(34.dp)
            )
            UiDesignStyle.IOS_27 -> Shapes(
                extraSmall = RoundedCornerShape(10.dp),
                small = RoundedCornerShape(14.dp),
                medium = RoundedCornerShape(24.dp),
                large = RoundedCornerShape(30.dp),
                extraLarge = RoundedCornerShape(36.dp)
            )
            UiDesignStyle.COLOR_OS -> Shapes(
                extraSmall = RoundedCornerShape(12.dp),
                small = RoundedCornerShape(18.dp),
                medium = RoundedCornerShape(24.dp),
                large = RoundedCornerShape(28.dp),
                extraLarge = RoundedCornerShape(34.dp)
            )
            UiDesignStyle.OXYGEN_OS_17 -> Shapes(
                extraSmall = RoundedCornerShape(8.dp),
                small = RoundedCornerShape(12.dp),
                medium = RoundedCornerShape(20.dp),
                large = RoundedCornerShape(24.dp),
                extraLarge = RoundedCornerShape(30.dp)
            )
            UiDesignStyle.STUDIO_OBSIDIAN -> Shapes(
                extraSmall = RoundedCornerShape(6.dp),
                small = RoundedCornerShape(10.dp),
                medium = RoundedCornerShape(16.dp),
                large = RoundedCornerShape(22.dp),
                extraLarge = RoundedCornerShape(28.dp)
            )
        }
    }

    val customization = remember(
        uiDesignStyle,
        uiAccentColor,
        uiIconStyle,
        animationProfile,
        darkTheme,
        dynamicPillEnabled,
        liquidGlassEffectsEnabled,
        oneUiViewingHeaderEnabled,
        performanceTurboEnabled,
        primaryAccent,
        secondaryAccent
    ) {
        UiCustomizationConfig(
            designStyle = uiDesignStyle,
            accentColor = uiAccentColor,
            iconStyle = uiIconStyle,
            animationProfile = animationProfile,
            isDarkTheme = darkTheme,
            dynamicPillEnabled = dynamicPillEnabled,
            liquidGlassEffectsEnabled = liquidGlassEffectsEnabled,
            oneUiViewingHeaderEnabled = oneUiViewingHeaderEnabled,
            performanceTurboEnabled = performanceTurboEnabled,
            cardCornerRadius = when (uiDesignStyle) {
                UiDesignStyle.ONE_UI_9 -> 28.dp
                UiDesignStyle.IOS_27 -> 28.dp
                UiDesignStyle.COLOR_OS -> 26.dp
                UiDesignStyle.OXYGEN_OS_17 -> 14.dp
                UiDesignStyle.STUDIO_OBSIDIAN -> 12.dp
            },
            innerCornerRadius = when (uiDesignStyle) {
                UiDesignStyle.ONE_UI_9 -> 20.dp
                UiDesignStyle.IOS_27 -> 18.dp
                UiDesignStyle.COLOR_OS -> 18.dp
                UiDesignStyle.OXYGEN_OS_17 -> 10.dp
                UiDesignStyle.STUDIO_OBSIDIAN -> 8.dp
            },
            dockCornerRadius = when (uiDesignStyle) {
                UiDesignStyle.ONE_UI_9 -> 30.dp
                UiDesignStyle.IOS_27 -> 38.dp
                UiDesignStyle.COLOR_OS -> 32.dp
                UiDesignStyle.OXYGEN_OS_17 -> 18.dp
                UiDesignStyle.STUDIO_OBSIDIAN -> 0.dp
            },
            glassBorderAlpha = when {
                !liquidGlassEffectsEnabled -> 0.16f
                uiDesignStyle == UiDesignStyle.IOS_27 -> 0.65f
                uiDesignStyle == UiDesignStyle.COLOR_OS -> 0.48f
                uiDesignStyle == UiDesignStyle.OXYGEN_OS_17 -> 0.34f
                uiDesignStyle == UiDesignStyle.ONE_UI_9 -> 0.30f
                else -> 0.22f
            },
            isLiquidGlass = liquidGlassEffectsEnabled &&
                (uiDesignStyle == UiDesignStyle.IOS_27 || uiDesignStyle == UiDesignStyle.COLOR_OS),
            isOneUi9 = uiDesignStyle == UiDesignStyle.ONE_UI_9,
            isColorOs = uiDesignStyle == UiDesignStyle.COLOR_OS,
            isOxygenOs17 = uiDesignStyle == UiDesignStyle.OXYGEN_OS_17,
            primaryAccent = primaryAccent,
            secondaryAccent = secondaryAccent
        )
    }

    CompositionLocalProvider(LocalUiCustomization provides customization) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MeldTypography,
            shapes = shapes,
            content = content
        )
    }
}
