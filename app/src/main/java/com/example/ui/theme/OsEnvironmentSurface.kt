package com.example.ui.theme

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.UiDesignStyle

/**
 * Full-screen GPU-accelerated atmospheric environment canvas rendered behind the transparent Scaffold.
 * Gives iOS 27 Liquid Glass real blurred optical bokeh behind translucent cards, ColorOS 16 real
 * Aquamorphic mist & ripple caustics, OxygenOS 16 carbon laser precision, and One UI 9 top dome depth.
 */
@Composable
fun OsEnvironmentBackdrop(
    isThermalThrottled: Boolean,
    modifier: Modifier = Modifier
) {
    val ui = LocalUiCustomization.current
    val baseBg = MaterialTheme.colorScheme.background
    val primary = ui.primaryAccent
    val secondary = ui.secondaryAccent
    val useGpuBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        ui.liquidGlassEffectsEnabled &&
        !isThermalThrottled &&
        (ui.designStyle == UiDesignStyle.IOS_27 || ui.designStyle == UiDesignStyle.COLOR_OS)

    val blurModifier = remember(useGpuBlur, ui.designStyle) {
        if (useGpuBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val radius = if (ui.designStyle == UiDesignStyle.IOS_27) 88f else 72f
            Modifier.graphicsLayer {
                renderEffect = RenderEffect
                    .createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
                    .asComposeRenderEffect()
            }
        } else {
            Modifier
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(blurModifier)
        ) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas
            when (ui.designStyle) {
                UiDesignStyle.IOS_27 -> {
                    val orbAlpha = if (ui.isDarkTheme) 0.42f else 0.34f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(primary.copy(alpha = orbAlpha), Color.Transparent),
                            center = Offset(w * 0.16f, h * 0.14f),
                            radius = w * 0.72f
                        ),
                        center = Offset(w * 0.16f, h * 0.14f),
                        radius = w * 0.72f
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(secondary.copy(alpha = orbAlpha * 0.92f), Color.Transparent),
                            center = Offset(w * 0.88f, h * 0.36f),
                            radius = w * 0.65f
                        ),
                        center = Offset(w * 0.88f, h * 0.36f),
                        radius = w * 0.65f
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(AuroraViolet.copy(alpha = orbAlpha * 0.8f), Color.Transparent),
                            center = Offset(w * 0.32f, h * 0.82f),
                            radius = w * 0.75f
                        ),
                        center = Offset(w * 0.32f, h * 0.82f),
                        radius = w * 0.75f
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = if (ui.isDarkTheme) 0.10f else 0.25f), Color.Transparent),
                            center = Offset(w * 0.75f, h * 0.10f),
                            radius = w * 0.45f
                        ),
                        center = Offset(w * 0.75f, h * 0.10f),
                        radius = w * 0.45f
                    )
                }

                UiDesignStyle.COLOR_OS -> {
                    val mistAlpha = if (ui.isDarkTheme) 0.34f else 0.28f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(AquamorphicTeal.copy(alpha = mistAlpha), Color.Transparent),
                            center = Offset(w * 0.78f, h * 0.16f),
                            radius = w * 0.76f
                        ),
                        center = Offset(w * 0.78f, h * 0.16f),
                        radius = w * 0.76f
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(secondary.copy(alpha = mistAlpha * 0.85f), Color.Transparent),
                            center = Offset(w * 0.18f, h * 0.56f),
                            radius = w * 0.68f
                        ),
                        center = Offset(w * 0.18f, h * 0.56f),
                        radius = w * 0.68f
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(EmeraldMint.copy(alpha = mistAlpha * 0.65f), Color.Transparent),
                            center = Offset(w * 0.65f, h * 0.90f),
                            radius = w * 0.58f
                        ),
                        center = Offset(w * 0.65f, h * 0.90f),
                        radius = w * 0.58f
                    )
                }

                UiDesignStyle.ONE_UI_9 -> {
                    val domeAlpha = if (ui.isDarkTheme) 0.22f else 0.14f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(primary.copy(alpha = domeAlpha), Color.Transparent),
                            center = Offset(w * 0.50f, -h * 0.04f),
                            radius = w * 0.92f
                        ),
                        center = Offset(w * 0.50f, -h * 0.04f),
                        radius = w * 0.92f
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(secondary.copy(alpha = domeAlpha * 0.5f), Color.Transparent),
                            center = Offset(w * 0.88f, h * 0.88f),
                            radius = w * 0.55f
                        ),
                        center = Offset(w * 0.88f, h * 0.88f),
                        radius = w * 0.55f
                    )
                }

                UiDesignStyle.OXYGEN_OS_17 -> {
                    // Crisp laser horizon + architectural telemetry grid (no mushy blur)
                    val glowAlpha = if (ui.isDarkTheme) 0.20f else 0.12f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(primary.copy(alpha = glowAlpha), Color.Transparent),
                            center = Offset(w * 0.10f, h * 0.08f),
                            radius = w * 0.62f
                        ),
                        center = Offset(w * 0.10f, h * 0.08f),
                        radius = w * 0.62f
                    )
                }

                UiDesignStyle.STUDIO_OBSIDIAN -> Unit
            }
        }

        // Crisp unblurred vector overlay details for ColorOS caustics & OxygenOS precision grid
        if (ui.designStyle == UiDesignStyle.COLOR_OS || ui.designStyle == UiDesignStyle.OXYGEN_OS_17) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) return@Canvas
                if (ui.designStyle == UiDesignStyle.COLOR_OS) {
                    val ringColor = AquamorphicTeal.copy(alpha = if (ui.isDarkTheme) 0.11f else 0.14f)
                    drawCircle(
                        color = ringColor,
                        radius = w * 0.42f,
                        center = Offset(w * 0.84f, h * 0.18f),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                    drawCircle(
                        color = ringColor.copy(alpha = ringColor.alpha * 0.65f),
                        radius = w * 0.56f,
                        center = Offset(w * 0.84f, h * 0.18f),
                        style = Stroke(width = 1.dp.toPx())
                    )
                } else if (ui.designStyle == UiDesignStyle.OXYGEN_OS_17) {
                    val lineAlpha = if (ui.isDarkTheme) 0.055f else 0.05f
                    val gridColor = primary.copy(alpha = lineAlpha)
                    val step = 56.dp.toPx()
                    var y = step
                    while (y < h) {
                        drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                        y += step
                    }
                    // Signature diagonal laser horizon line across upper canvas
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                primary.copy(alpha = 0.45f),
                                secondary.copy(alpha = 0.18f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(0f, h * 0.04f),
                        end = Offset(w * 0.85f, h * 0.14f),
                        strokeWidth = 1.5.dp.toPx()
                    )
                }
            }
        }
    }
}

/**
 * Real OS-adaptive card container replacing uniform Material Surfaces:
 * - iOS 27 Liquid Glass: Frosted translucent refraction, specular internal sheen & prism catchlight rim
 * - ColorOS 16: Asymmetric Aquamorphic pebble glass with top mist luminescence
 * - OxygenOS 16: Sharp 14.dp Flux carbon panel with left 3.dp vertical laser-accent bar
 * - One UI 9: Samsung 28.dp Squircle high-contrast grouped block
 * - Studio Reference: Crisp 12.dp mastering rack panel
 */
@Composable
fun OsCardSurface(
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    selected: Boolean = false,
    shape: Shape? = null,
    containerColor: Color? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val ui = LocalUiCustomization.current
    val resolvedShape = shape ?: ui.cardShape
    val accent = accentColor ?: ui.primaryAccent
    val surfaceBase = containerColor ?: MaterialTheme.colorScheme.surface

    val resolvedBg = when {
        containerColor != null -> containerColor
        ui.designStyle == UiDesignStyle.IOS_27 && ui.liquidGlassEffectsEnabled ->
            surfaceBase.copy(alpha = if (ui.isDarkTheme) 0.56f else 0.70f)
        ui.designStyle == UiDesignStyle.COLOR_OS && ui.liquidGlassEffectsEnabled ->
            surfaceBase.copy(alpha = if (ui.isDarkTheme) 0.72f else 0.82f)
        ui.designStyle == UiDesignStyle.ONE_UI_9 ->
            surfaceBase.copy(alpha = if (ui.isDarkTheme) 0.94f else 0.97f)
        ui.designStyle == UiDesignStyle.OXYGEN_OS_17 ->
            surfaceBase.copy(alpha = if (ui.isDarkTheme) 0.93f else 0.96f)
        else -> surfaceBase
    }

    val borderBrush = remember(
        ui.designStyle,
        ui.liquidGlassEffectsEnabled,
        ui.isDarkTheme,
        accent,
        selected
    ) {
        when (ui.designStyle) {
            UiDesignStyle.IOS_27 -> {
                if (ui.liquidGlassEffectsEnabled) {
                    Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (ui.isDarkTheme) 0.68f else 0.92f),
                            accent.copy(alpha = if (selected) 0.82f else 0.42f),
                            ui.secondaryAccent.copy(alpha = 0.28f),
                            Color.White.copy(alpha = if (ui.isDarkTheme) 0.26f else 0.60f)
                        )
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(accent.copy(alpha = 0.35f), Color.White.copy(alpha = 0.16f))
                    )
                }
            }
            UiDesignStyle.COLOR_OS -> Brush.linearGradient(
                colors = listOf(
                    AquamorphicTeal.copy(alpha = if (selected) 0.78f else 0.44f),
                    Color.White.copy(alpha = if (ui.isDarkTheme) 0.30f else 0.72f),
                    accent.copy(alpha = 0.30f)
                )
            )
            UiDesignStyle.OXYGEN_OS_17 -> Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = if (selected) 0.85f else 0.46f),
                    Color.White.copy(alpha = if (ui.isDarkTheme) 0.14f else 0.28f)
                )
            )
            UiDesignStyle.ONE_UI_9 -> Brush.verticalGradient(
                colors = listOf(
                    if (selected) accent.copy(alpha = 0.68f) else Color.White.copy(alpha = if (ui.isDarkTheme) 0.18f else 0.55f),
                    if (selected) accent.copy(alpha = 0.36f) else Color.Gray.copy(alpha = 0.16f)
                )
            )
            UiDesignStyle.STUDIO_OBSIDIAN -> Brush.linearGradient(
                colors = listOf(
                    (if (selected) accent else Color.Gray).copy(alpha = 0.45f),
                    Color.Gray.copy(alpha = 0.22f)
                )
            )
        }
    }

    val sheenModifier = Modifier.drawBehind {
        when (ui.designStyle) {
            UiDesignStyle.IOS_27 -> if (ui.liquidGlassEffectsEnabled) {
                // Specular liquid glass top-left caustic sheen + bottom prism reflection
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (ui.isDarkTheme) 0.15f else 0.38f),
                            Color.Transparent,
                            accent.copy(alpha = if (ui.isDarkTheme) 0.08f else 0.05f)
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                )
            }
            UiDesignStyle.COLOR_OS -> if (ui.liquidGlassEffectsEnabled) {
                // Aquamorphic top mist wash
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            AquamorphicTeal.copy(alpha = if (ui.isDarkTheme) 0.10f else 0.08f),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = size.height * 0.55f
                    )
                )
            }
            UiDesignStyle.OXYGEN_OS_17 -> {
                // Signature OxygenOS left 3.dp vertical laser-accent spine
                val barW = 3.dp.toPx()
                val padV = 12.dp.toPx()
                if (size.height > padV * 2f) {
                    drawRoundRect(
                        color = accent.copy(alpha = if (selected) 0.95f else 0.70f),
                        topLeft = Offset(0f, padV),
                        size = Size(barW, size.height - padV * 2f),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                }
            }
            UiDesignStyle.ONE_UI_9 -> if (ui.liquidGlassEffectsEnabled) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (ui.isDarkTheme) 0.05f else 0.22f),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = size.height * 0.35f
                    )
                )
            }
            UiDesignStyle.STUDIO_OBSIDIAN -> Unit
        }
    }

    val borderWidth = when {
        selected -> 1.5.dp
        ui.designStyle == UiDesignStyle.IOS_27 && ui.liquidGlassEffectsEnabled -> 1.25.dp
        else -> 1.dp
    }

    Surface(
        shape = resolvedShape,
        color = resolvedBg,
        tonalElevation = if (ui.isLiquidGlass) 2.dp else 1.dp,
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .clip(resolvedShape)
                .then(sheenModifier)
                .border(borderWidth, borderBrush, resolvedShape)
                .padding(contentPadding),
            content = content
        )
    }
}

/**
 * OS-authentic screen header adapting layout, breathing height, and typography across OS modes:
 * - One UI 9: Generous Samsung Comfort Viewing top space & bold display title
 * - iOS 27 Liquid Glass: Clean Apple large title + specular glass status pill
 * - ColorOS 16: Aquamorphic water-drop orb + rounded title + Trinity badge
 * - OxygenOS 16: Technical uppercase micro-tag (`OXYGENOS 16 // FLUX`) + left crimson accent bar
 */
@Composable
fun OsScreenHeader(
    title: String,
    subtitle: String,
    oneUiViewingHeaderEnabled: Boolean,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val ui = LocalUiCustomization.current
    val topBreath = when {
        ui.isOneUi9 && oneUiViewingHeaderEnabled -> 18.dp
        ui.designStyle == UiDesignStyle.IOS_27 -> 6.dp
        ui.isColorOs -> 8.dp
        else -> 4.dp
    }
    val bottomBreath = when {
        ui.isOneUi9 && oneUiViewingHeaderEnabled -> 10.dp
        else -> 4.dp
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = topBreath, bottom = bottomBreath)
    ) {
        when (ui.designStyle) {
            UiDesignStyle.OXYGEN_OS_17 -> {
                Text(
                    text = "OXYGENOS 16 // FAST & SMOOTH",
                    style = MaterialTheme.typography.labelSmall,
                    color = ui.primaryAccent,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(28.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(ui.primaryAccent)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    trailing?.invoke()
                }
            }

            UiDesignStyle.COLOR_OS -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(AquamorphicTeal, LiquidCyan)
                                )
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = badgeText ?: "COLOROS 16 • AQUAMORPHIC",
                        style = MaterialTheme.typography.labelSmall,
                        color = AquamorphicTeal,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    trailing?.invoke()
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            UiDesignStyle.IOS_27 -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = badgeText ?: "iOS 27 • LIQUID GLASS",
                            style = MaterialTheme.typography.labelSmall,
                            color = ui.primaryAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    trailing?.invoke()
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            UiDesignStyle.ONE_UI_9 -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (oneUiViewingHeaderEnabled) {
                            Text(
                                text = badgeText ?: "ONE UI 9 • COMFORT VIEW",
                                style = MaterialTheme.typography.labelSmall,
                                color = ui.primaryAccent,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        Text(
                            text = title,
                            style = if (oneUiViewingHeaderEnabled) {
                                MaterialTheme.typography.displaySmall
                            } else {
                                MaterialTheme.typography.headlineSmall
                            },
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    trailing?.invoke()
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            UiDesignStyle.STUDIO_OBSIDIAN -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    trailing?.invoke()
                }
            }
        }
    }
}
