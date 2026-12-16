package com.example.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.R
import com.example.data.model.AnimationProfile
import com.example.data.model.AudioTrackItem
import com.example.data.model.OutputEndpointCategory
import com.example.data.model.SignalPathState
import com.example.data.model.UiDesignStyle
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AppIcons
import com.example.ui.theme.AquamorphicTeal
import com.example.ui.theme.LocalUiCustomization
import com.example.ui.theme.OsCardSurface
import com.example.ui.theme.PrecisionCyan
import com.example.ui.theme.SignalGreen
import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import com.example.data.model.DownloadStatus
import com.example.data.repository.DownloadProgressState
import com.example.ui.LockDialogMaxRefreshRate
import com.example.ui.theme.StudioViolet
import com.example.ui.theme.contrastOnColor
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

fun Modifier.pressBounce(
    interactionSource: MutableInteractionSource,
    profile: AnimationProfile
): Modifier {
    if (profile == AnimationProfile.TURBO_ZERO) return this
    return composed {
        val isPressed by interactionSource.collectIsPressedAsState()
        val scaleTarget = if (isPressed) {
            if (profile == AnimationProfile.SPRING_BOUNCE) 0.945f else 0.975f
        } else {
            1f
        }
        val scale by animateFloatAsState(
            targetValue = scaleTarget,
            animationSpec = if (profile == AnimationProfile.SPRING_BOUNCE) {
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
            } else {
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
            },
            label = "pressScale"
        )
        this.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    }
}

@Composable
fun StyledFeatureCard(
    modifier: Modifier = Modifier,
    accentBorderColor: Color? = null,
    shape: Shape? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val ui = LocalUiCustomization.current
    val animModifier = if (!ui.performanceTurboEnabled && ui.animationProfile != AnimationProfile.TURBO_ZERO) {
        Modifier.animateContentSize(
            animationSpec = spring(
                dampingRatio = if (ui.animationProfile == AnimationProfile.SPRING_BOUNCE) {
                    Spring.DampingRatioLowBouncy
                } else {
                    Spring.DampingRatioNoBouncy
                },
                stiffness = Spring.StiffnessMediumLow
            )
        )
    } else {
        Modifier
    }
    OsCardSurface(
        modifier = modifier.then(animModifier),
        accentColor = accentBorderColor,
        shape = shape,
        contentPadding = contentPadding,
        content = content
    )
}

@Composable
fun StyledFeatureIconBadge(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    val ui = LocalUiCustomization.current
    val shape = ui.iconContainerShape
    val bgBrush = remember(tint, ui.liquidGlassEffectsEnabled) {
        if (ui.liquidGlassEffectsEnabled) {
            Brush.linearGradient(
                colors = listOf(
                    tint.copy(alpha = 0.28f),
                    tint.copy(alpha = 0.11f)
                )
            )
        } else {
            Brush.linearGradient(colors = listOf(tint.copy(alpha = 0.16f), tint.copy(alpha = 0.16f)))
        }
    }
    val borderBrush = remember(tint, ui.isLiquidGlass) {
        if (ui.isLiquidGlass) {
            Brush.verticalGradient(
                colors = listOf(Color.White.copy(alpha = 0.45f), tint.copy(alpha = 0.25f))
            )
        } else {
            null
        }
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bgBrush)
            .then(
                if (borderBrush != null) {
                    Modifier.border(1.dp, borderBrush, shape)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint)
    }
}

@Composable
fun LiveSpectrumGlyph(
    isActive: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    val ui = LocalUiCustomization.current
    if (!isActive || ui.animationProfile == AnimationProfile.TURBO_ZERO) {
        Canvas(modifier = modifier.size(width = 18.dp, height = 14.dp)) {
            val w = size.width / 5f
            val heights = floatArrayOf(0.45f, 0.85f, 0.6f)
            for (i in 0..2) {
                val h = size.height * heights[i]
                drawRoundRect(
                    color = color,
                    topLeft = Offset(i * (w * 1.6f), size.height - h),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(w / 2f, w / 2f)
                )
            }
        }
        return
    }
    // Single phase transition read inside Canvas.onDraw -> 0 composable recompositions per frame
    val transition = rememberInfiniteTransition(label = "spectrum")
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 6.283185f,
        animationSpec = infiniteRepeatable(
            animation = tween(840, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spectrumPhase"
    )
    Canvas(modifier = modifier.size(width = 18.dp, height = 14.dp)) {
        val p = phase.value
        val w = size.width / 5f
        val bar1 = 0.30f + 0.65f * ((sin(p) + 1f) * 0.5f)
        val bar2 = 0.30f + 0.65f * ((sin(p + 2.094f) + 1f) * 0.5f)
        val bar3 = 0.30f + 0.65f * ((sin(p + 4.188f) + 1f) * 0.5f)
        val vals = floatArrayOf(bar1, bar2, bar3)
        for (i in 0..2) {
            val h = size.height * vals[i]
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (w * 1.6f), size.height - h),
                size = Size(w, h),
                cornerRadius = CornerRadius(w / 2f, w / 2f)
            )
        }
    }
}

@Composable
fun EnvironmentModeQuickBar(
    activeStyle: UiDesignStyle,
    onSelectStyle: (UiDesignStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    val ui = LocalUiCustomization.current
    val outerShape = when (ui.designStyle) {
        UiDesignStyle.IOS_27 -> CircleShape
        UiDesignStyle.COLOR_OS -> RoundedCornerShape(
            topStart = 24.dp,
            topEnd = 16.dp,
            bottomStart = 16.dp,
            bottomEnd = 24.dp
        )
        UiDesignStyle.OXYGEN_OS_17 -> RoundedCornerShape(10.dp)
        UiDesignStyle.ONE_UI_9 -> RoundedCornerShape(22.dp)
        UiDesignStyle.STUDIO_OBSIDIAN -> RoundedCornerShape(12.dp)
    }
    val chipShape = when (ui.designStyle) {
        UiDesignStyle.IOS_27 -> CircleShape
        UiDesignStyle.COLOR_OS -> RoundedCornerShape(
            topStart = 18.dp,
            topEnd = 10.dp,
            bottomStart = 10.dp,
            bottomEnd = 18.dp
        )
        UiDesignStyle.OXYGEN_OS_17 -> RoundedCornerShape(8.dp)
        UiDesignStyle.ONE_UI_9 -> RoundedCornerShape(18.dp)
        UiDesignStyle.STUDIO_OBSIDIAN -> RoundedCornerShape(8.dp)
    }
    val outerBg = when {
        ui.designStyle == UiDesignStyle.IOS_27 && ui.liquidGlassEffectsEnabled ->
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (ui.isDarkTheme) 0.56f else 0.72f)
        ui.designStyle == UiDesignStyle.COLOR_OS && ui.liquidGlassEffectsEnabled ->
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (ui.isDarkTheme) 0.70f else 0.84f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }
    val outerBorder = when {
        ui.designStyle == UiDesignStyle.IOS_27 && ui.liquidGlassEffectsEnabled ->
            Brush.horizontalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (ui.isDarkTheme) 0.55f else 0.9f),
                    ui.primaryAccent.copy(alpha = 0.45f),
                    Color.White.copy(alpha = 0.25f)
                )
            )
        ui.designStyle == UiDesignStyle.COLOR_OS ->
            Brush.horizontalGradient(
                colors = listOf(AquamorphicTeal.copy(alpha = 0.55f), Color.White.copy(alpha = 0.30f))
            )
        ui.designStyle == UiDesignStyle.OXYGEN_OS_17 ->
            Brush.horizontalGradient(
                colors = listOf(ui.primaryAccent.copy(alpha = 0.50f), MaterialTheme.colorScheme.outlineVariant)
            )
        else ->
            Brush.horizontalGradient(
                colors = listOf(MaterialTheme.colorScheme.outlineVariant, MaterialTheme.colorScheme.outlineVariant)
            )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(outerBg)
            .border(1.dp, outerBorder, outerShape)
            .horizontalScroll(rememberScrollState())
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        UiDesignStyle.entries.forEach { style ->
            val selected = activeStyle == style
            val chipLabel = when (style) {
                UiDesignStyle.ONE_UI_9 -> "One UI 9"
                UiDesignStyle.IOS_27 -> "iOS 27 Glass"
                UiDesignStyle.COLOR_OS -> "ColorOS 16"
                UiDesignStyle.OXYGEN_OS_17 -> "OxygenOS 16"
                UiDesignStyle.STUDIO_OBSIDIAN -> "Studio"
            }
            val bg = when {
                !selected -> Color.Transparent
                ui.designStyle == UiDesignStyle.IOS_27 -> ui.primaryAccent.copy(alpha = 0.26f)
                else -> ui.primaryAccent
            }
            val fg = when {
                !selected && ui.isDarkTheme -> Color.White.copy(alpha = 0.85f)
                !selected -> MaterialTheme.colorScheme.onSurfaceVariant
                ui.designStyle == UiDesignStyle.IOS_27 -> Color.White
                else -> contrastOnColor(ui.primaryAccent)
            }
            val chipBorder = if (selected && ui.designStyle == UiDesignStyle.IOS_27) {
                Modifier.border(1.dp, Color.White.copy(alpha = 0.55f), chipShape)
            } else {
                Modifier
            }
            val onClick = remember(style, onSelectStyle) { { onSelectStyle(style) } }
            Box(
                modifier = Modifier
                    .clip(chipShape)
                    .background(bg)
                    .then(chipBorder)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("quick_env_mode_${style.key}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = chipLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = fg,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

fun formatKhz(hz: Int): String {
    if (hz <= 0) return "-- kHz"
    val khz = hz / 1000.0
    return if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format(Locale.US, "%.1f kHz", khz)
}

@Composable
fun AlbumArtImage(
    artUri: android.net.Uri?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    maxImageSizePx: Int = 720
) {
    val context = LocalContext.current
    val candidates = remember(artUri) {
        if (artUri == null) {
            emptyList()
        } else {
            val raw = artUri.toString()
            if (raw.contains("ytimg.com/vi/") && raw.contains("maxresdefault.jpg")) {
                listOf(
                    raw,
                    raw.replace("maxresdefault.jpg", "hq720.jpg"),
                    raw.replace("maxresdefault.jpg", "sddefault.jpg"),
                    raw.replace("maxresdefault.jpg", "hqdefault.jpg")
                )
            } else {
                listOf(raw)
            }
        }
    }
    var candidateIdx by remember(artUri) { mutableIntStateOf(0) }
    val activeModelUrl = candidates.getOrNull(candidateIdx)
    val clampedSizePx = maxImageSizePx.coerceIn(192, 1080)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        if (activeModelUrl != null) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(activeModelUrl)
                    .size(clampedSizePx)
                    .precision(Precision.INEXACT)
                    .allowHardware(true)
                    .crossfade(120)
                    .build(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = {
                    if (candidateIdx + 1 < candidates.size) {
                        candidateIdx += 1
                    }
                },
                error = {
                    Image(
                        painter = painterResource(id = R.drawable.img_default_album_art_1795803128153),
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                },
                loading = {
                    Image(
                        painter = painterResource(id = R.drawable.img_default_album_art_1795803128153),
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            )
        } else {
            Image(
                painter = painterResource(id = R.drawable.img_default_album_art_1795803128153),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun SpecBadgePill(
    text: String,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    val badgeShape = LocalUiCustomization.current.badgeShape
    Box(
        modifier = modifier
            .clip(badgeShape)
            .background(accentColor.copy(alpha = 0.14f))
            .border(1.dp, accentColor.copy(alpha = 0.38f), badgeShape)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accentColor,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
fun MiniPlayerBar(
    track: AudioTrackItem,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    positionMs: Long,
    durationMs: Long,
    signalPath: SignalPathState,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ui = LocalUiCustomization.current
    val interaction = remember { MutableInteractionSource() }
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val animatedProgress = if (ui.performanceTurboEnabled || ui.animationProfile == AnimationProfile.TURBO_ZERO) {
        progress
    } else {
        val smooth by animateFloatAsState(
            targetValue = progress,
            animationSpec = tween(durationMillis = 180, easing = LinearEasing),
            label = "miniProgress"
        )
        smooth
    }

    OsCardSurface(
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .pressBounce(interaction, ui.animationProfile)
            .testTag("mini_player_bar")
            .clickable(interactionSource = interaction, indication = null, onClick = onOpenNowPlaying),
        accentColor = if (signalPath.isBitPerfectActive) PrecisionCyan else ui.primaryAccent,
        containerColor = if (ui.isLiquidGlass) {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (ui.isDarkTheme) 0.62f else 0.76f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentPadding = 0.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlbumArtImage(
                    artUri = track.albumArtUri,
                    contentDescription = "${track.album} artwork",
                    modifier = Modifier.size(46.dp),
                    cornerRadius = 10.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        val isUsbDacActive = signalPath.outputCategory == OutputEndpointCategory.USB_DAC
                        val routeColor = when {
                            signalPath.isExclusiveUsbClaimed || (isUsbDacActive && signalPath.isBitPerfectActive) -> PrecisionCyan
                            isUsbDacActive -> PrecisionCyan
                            signalPath.outputCategory == OutputEndpointCategory.AUX_WIRED -> SignalGreen
                            else -> AmberGold
                        }
                        val badgeText = remember(
                            signalPath.isExclusiveUsbClaimed,
                            isUsbDacActive,
                            signalPath.sourceBitDepth,
                            signalPath.negotiatedSampleRateHz,
                            track.formatLabel
                        ) {
                            when {
                                signalPath.isExclusiveUsbClaimed -> "USB EXCL • ${signalPath.sourceBitDepth}-bit • ${formatKhz(signalPath.negotiatedSampleRateHz)}"
                                isUsbDacActive -> "USB DAC • ${signalPath.sourceBitDepth}-bit • ${formatKhz(signalPath.negotiatedSampleRateHz)}"
                                else -> "${track.formatLabel} • ${formatKhz(signalPath.negotiatedSampleRateHz)}"
                            }
                        }
                        SpecBadgePill(
                            text = badgeText,
                            accentColor = routeColor
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_player_play_pause")
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .size(42.dp)
                ) {
                    Icon(
                        imageVector = if (isPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onNext,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_player_next")
                ) {
                    Icon(
                        imageVector = AppIcons.SkipNext,
                        contentDescription = "Next track",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (isBuffering && positionMs == 0L) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = if (signalPath.isBitPerfectActive) PrecisionCyan else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                )
            } else {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = if (signalPath.isBitPerfectActive) PrecisionCyan else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                )
            }
        }
    }
}

@Composable
fun WaveformScrubber(
    trackId: Long,
    positionMs: Long,
    durationMs: Long,
    isBitPerfect: Boolean,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val bars = remember(trackId) {
        List(56) { idx ->
            val seed = (abs(trackId * 31 + idx * 17) % 100) / 100f
            val wave = abs(sin(idx * 0.42f + seed * 3.14f))
            (0.22f + wave * 0.78f).coerceIn(0.2f, 1f)
        }
    }
    val fraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val activeColor = if (isBitPerfect) PrecisionCyan else AmberGold
    val inactiveColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("waveform_scrubber")
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        if (durationMs > 0L && size.width > 0) {
                            val pct = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onSeekTo((pct * durationMs).toLong())
                        }
                    }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        if (durationMs > 0L && size.width > 0) {
                            val pct = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onSeekTo((pct * durationMs).toLong())
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val count = bars.size
                val slotWidth = size.width / count.toFloat()
                val barWidth = (slotWidth * 0.56f).coerceAtLeast(3f)
                val centerY = size.height / 2f
                val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
                val activeCutoff = (count * fraction).toInt()

                for (idx in 0 until count) {
                    val amp = bars[idx]
                    val color = if (idx <= activeCutoff) activeColor else inactiveColor
                    val barHeight = size.height * amp * 0.86f
                    val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, centerY - barHeight / 2f),
                        size = Size(barWidth, barHeight),
                        cornerRadius = corner
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatDurationMs(positionMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (durationMs > 0L) {
                    "-${formatDurationMs((durationMs - positionMs).coerceAtLeast(0L))}"
                } else if (positionMs > 0L) {
                    "LIVE"
                } else {
                    "--:--"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (durationMs <= 0L && positionMs > 0L) SignalGreen else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun SignalPathCard(
    signalPath: SignalPathState,
    modifier: Modifier = Modifier
) {
    val ui = LocalUiCustomization.current
    OsCardSurface(
        modifier = modifier,
        accentColor = if (signalPath.isBitPerfectActive || signalPath.isExclusiveUsbClaimed) {
            SignalGreen
        } else {
            ui.primaryAccent
        }
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "SIGNAL PATH TELEMETRY",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                if (signalPath.isBitPerfectActive || signalPath.isExclusiveUsbClaimed) {
                    SpecBadgePill(
                        text = if (signalPath.isExclusiveUsbClaimed) "USB EXCLUSIVE LOCK" else "BIT-PERFECT",
                        accentColor = SignalGreen
                    )
                } else {
                    SpecBadgePill(
                        text = formatKhz(signalPath.negotiatedSampleRateHz),
                        accentColor = PrecisionCyan
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            SignalStageRow(
                step = "01",
                label = "Source",
                detail = if (signalPath.sourceSampleRateHz > 0) {
                    "${signalPath.sourceFormat} • ${signalPath.sourceBitDepth}-bit • ${formatKhz(signalPath.sourceSampleRateHz)}"
                } else {
                    "Standby (Select track or Signal Lab)"
                },
                accent = AmberGold
            )
            SignalConnector()
            SignalStageRow(
                step = "02",
                label = "Decoder",
                detail = signalPath.decoderName,
                accent = StudioViolet
            )
            SignalConnector()
            SignalStageRow(
                step = "03",
                label = "DSP Stage",
                detail = signalPath.dspStageLabel,
                accent = if (signalPath.isDspBypassed) SignalGreen else AmberGold
            )
            SignalConnector()
            SignalStageRow(
                step = "04",
                label = "Transport",
                detail = signalPath.activeTransport,
                accent = PrecisionCyan
            )
            SignalConnector()
            SignalStageRow(
                step = "05",
                label = "Output DAC",
                detail = "${signalPath.outputDeviceName} • ${formatKhz(signalPath.negotiatedSampleRateHz)} (${signalPath.negotiatedBitDepthLabel})",
                accent = SignalGreen
            )
        }
    }
}

@Composable
private fun SignalStageRow(
    step: String,
    label: String,
    detail: String,
    accent: Color
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = step,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SignalConnector() {
    Box(
        modifier = Modifier
            .padding(start = 13.dp, top = 2.dp, bottom = 2.dp)
            .width(2.dp)
            .height(10.dp)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    )
}



@Composable
fun endpointIcon(category: OutputEndpointCategory) = when (category) {
    OutputEndpointCategory.USB_DAC -> AppIcons.Usb
    OutputEndpointCategory.AUX_WIRED -> AppIcons.Headphones
    OutputEndpointCategory.BLUETOOTH -> AppIcons.GraphicEq
    OutputEndpointCategory.SPEAKER -> AppIcons.Speaker
    OutputEndpointCategory.OTHER -> AppIcons.GraphicEq
}

fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

fun shareTrackIntent(context: Context, track: AudioTrackItem) {
    val uriStr = track.contentUri.toString()
    val shareBody = buildString {
        append("${track.title} — ${track.artist}")
        if (track.album.isNotBlank()) append(" (${track.album})")
        append("\n${track.specSummary}")
        if (uriStr.startsWith("http://") || uriStr.startsWith("https://")) {
            append("\n$uriStr")
        }
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "${track.title} — ${track.artist}")
        putExtra(Intent.EXTRA_TEXT, shareBody)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Share Track"))
    }
}

@Composable
fun TrackDownloadActionButton(
    track: AudioTrackItem,
    downloadState: DownloadProgressState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDeleteDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val status = downloadState?.status ?: track.downloadStatus
    val isDownloading = status == DownloadStatus.DOWNLOADING || status == DownloadStatus.QUEUED
    val isDownloaded = track.isDownloaded || status == DownloadStatus.COMPLETED

    when {
        isDownloading -> {
            Box(
                modifier = modifier
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onCancel),
                contentAlignment = Alignment.Center
            ) {
                val progress = (downloadState?.progress ?: track.downloadProgress).coerceIn(0.05f, 1f)
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.5.dp,
                    color = PrecisionCyan
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancel download",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        isDownloaded -> {
            IconButton(
                onClick = onDeleteDownload,
                modifier = modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = AppIcons.DownloadDone,
                    contentDescription = "Downloaded offline (tap to remove)",
                    tint = SignalGreen
                )
            }
        }
        status == DownloadStatus.FAILED -> {
            IconButton(
                onClick = onDownload,
                modifier = modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = AppIcons.ErrorOutline,
                    contentDescription = "Retry download",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
        track.isRemoteStream && !track.isLiveRadioStream -> {
            IconButton(
                onClick = onDownload,
                modifier = modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = AppIcons.Download,
                    contentDescription = "Download for offline playback",
                    tint = PrecisionCyan
                )
            }
        }
    }
}

@Composable
fun TrackInspectorDialog(
    track: AudioTrackItem,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onDownload: (() -> Unit)? = null,
    onDeleteDownload: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            LockDialogMaxRefreshRate()
            Text(
                "Audio Track Inspector",
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "${track.artist} • ${track.album}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                InspectorRow("Format", "${track.formatLabel} (${track.mimeType})")
                InspectorRow("Resolution", "${track.bitDepth}-bit / ${formatKhz(track.sampleRateHz)}")
                InspectorRow("Bitrate", if (track.bitrateKbps > 0) "${track.bitrateKbps} kbps" else "Variable / Lossless")
                InspectorRow("Channels", "${track.channels} ch")
                InspectorRow("Duration", if (track.durationMs > 0L) formatDurationMs(track.durationMs) else "Stream")
                if (track.fileSizeBytes > 0L) {
                    InspectorRow("File Size", formatByteSize(track.fileSizeBytes))
                }
                InspectorRow(
                    "Storage",
                    when {
                        track.isDownloaded -> "Offline Download (${track.localFilePath ?: "Private Store"})"
                        track.isUploaded -> "Uploaded Local Copy"
                        track.isRemoteStream -> track.streamSourceLabel ?: "Cloud Stream"
                        else -> track.folderPath
                    }
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (track.isDownloaded && onDeleteDownload != null) {
                    TextButton(onClick = {
                        onDeleteDownload()
                        onDismiss()
                    }) {
                        Icon(AppIcons.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Remove File")
                    }
                } else if (track.isRemoteStream && !track.isLiveRadioStream && onDownload != null) {
                    TextButton(onClick = {
                        onDownload()
                        onDismiss()
                    }) {
                        Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Download")
                    }
                }
                TextButton(onClick = {
                    onShare()
                    onDismiss()
                }) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Share")
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

@Composable
private fun InspectorRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
