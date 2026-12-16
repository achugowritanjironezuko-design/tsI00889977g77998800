package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.Window
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.flow.distinctUntilChanged

data class DisplayModeCandidate(
    val modeId: Int,
    val physicalWidth: Int,
    val physicalHeight: Int,
    val refreshRateHz: Float
)

val LocalMaxRefreshRateHz = staticCompositionLocalOf<Float?> { null }

object DisplayRefreshRateHelper {

    /**
     * Selects the highest supported refresh rate at the current panel resolution (40 Hz, 60 Hz,
     * 90 Hz, 120 Hz, 144 Hz, 165 Hz, or any refresh rate the panel supports) without altering resolution.
     */
    fun pickBestDisplayMode(
        currentWidth: Int,
        currentHeight: Int,
        modes: List<DisplayModeCandidate>
    ): DisplayModeCandidate? {
        val validModes = modes.filter { it.refreshRateHz.isFinite() && it.refreshRateHz > 0f }
        if (validModes.isEmpty()) return null
        val sameResModes = if (currentWidth > 0 && currentHeight > 0) {
            validModes.filter { it.physicalWidth == currentWidth && it.physicalHeight == currentHeight }
        } else {
            emptyList()
        }
        val pool = sameResModes.ifEmpty { validModes }
        return pool.maxByOrNull { it.refreshRateHz }
    }

    /**
     * Preserves the exact detected display refresh rate without forcing or clamping to a hardcoded ceiling/floor.
     * 40 Hz -> 40f, 60 Hz -> 60f, 90 Hz -> 90f, 120 Hz -> 120f, 144 Hz -> 144f, any -> that rate.
     */
    fun resolveTargetFrameRateHz(detectedMaxHz: Float?): Float? {
        val hz = detectedMaxHz ?: return null
        return if (hz.isFinite() && hz > 0f) hz else null
    }

    @Suppress("DEPRECATION")
    fun resolveDisplay(context: Context, view: View? = null): Display? {
        view?.display?.let { return it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { context.display }.getOrNull()?.let { return it }
        }
        tailrec fun Context.findActivity(): Activity? = when (this) {
            is Activity -> this
            is ContextWrapper -> baseContext.findActivity()
            else -> null
        }
        context.findActivity()?.let { activity ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity.display?.let { return it }
            }
            activity.windowManager?.defaultDisplay?.let { return it }
        }
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        return dm?.getDisplay(Display.DEFAULT_DISPLAY)
    }

    @Suppress("DEPRECATION")
    fun getMaxSupportedRefreshRateHz(context: Context, view: View? = null): Float? {
        val display = resolveDisplay(context, view) ?: return null
        val currentMode = display.mode
        val supported = display.supportedModes?.map {
            DisplayModeCandidate(
                modeId = it.modeId,
                physicalWidth = it.physicalWidth,
                physicalHeight = it.physicalHeight,
                refreshRateHz = it.refreshRate
            )
        }.orEmpty()
        val best = pickBestDisplayMode(
            currentWidth = currentMode?.physicalWidth ?: 0,
            currentHeight = currentMode?.physicalHeight ?: 0,
            modes = supported
        )
        return resolveTargetFrameRateHz(best?.refreshRateHz ?: currentMode?.refreshRate ?: display.refreshRate)
    }

    /**
     * Pins an Activity [Window] to its display's true maximum supported refresh rate (40/60/90/120/144/any Hz).
     */
    @Suppress("DEPRECATION")
    fun applyMaxRefreshRate(activity: Activity): Float? {
        val display = resolveDisplay(activity, activity.window?.decorView) ?: return null
        val applied = applyWindowMaxRefreshRate(activity.window, display)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            activity.window?.decorView?.let { decor ->
                applyViewHighRefreshRate(decor, applied)
            }
        }
        return applied
    }

    @Suppress("DEPRECATION")
    fun applyWindowMaxRefreshRate(window: Window?, display: Display?): Float? {
        if (window == null || display == null) return null
        val currentMode = display.mode
        val supported = display.supportedModes?.map {
            DisplayModeCandidate(
                modeId = it.modeId,
                physicalWidth = it.physicalWidth,
                physicalHeight = it.physicalHeight,
                refreshRateHz = it.refreshRate
            )
        }.orEmpty()

        val best = pickBestDisplayMode(
            currentWidth = currentMode?.physicalWidth ?: 0,
            currentHeight = currentMode?.physicalHeight ?: 0,
            modes = supported
        )
        val targetHz = resolveTargetFrameRateHz(
            best?.refreshRateHz ?: currentMode?.refreshRate ?: display.refreshRate
        ) ?: return null

        runCatching {
            val lp = window.attributes
            var changed = false
            if (best != null && lp.preferredDisplayModeId != best.modeId) {
                lp.preferredDisplayModeId = best.modeId
                changed = true
            }
            if (lp.preferredRefreshRate != targetHz) {
                lp.preferredRefreshRate = targetHz
                changed = true
            }
            if (changed) {
                window.attributes = lp
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                window.isFrameRatePowerSavingsBalanced = false
            }
        }
        return targetHz
    }

    fun findDialogWindow(view: View): Window? {
        var parent = view.parent
        while (parent != null) {
            if (parent is DialogWindowProvider) {
                return parent.window
            }
            parent = parent.parent
        }
        return null
    }

    fun applyViewHighRefreshRate(view: View, targetHz: Float? = null) {
        val resolvedHz = resolveTargetFrameRateHz(targetHz)
            ?: getMaxSupportedRefreshRateHz(view.context, view)
            ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            runCatching {
                if (view.requestedFrameRate != resolvedHz) {
                    view.requestedFrameRate = resolvedHz
                }
            }
        }
    }
}

/**
 * Observes [DisplayManager.DisplayListener] so any display mode or refresh-rate change on the device
 * (40 Hz, 60 Hz, 90 Hz, 120 Hz, 144 Hz, foldable switches, external monitors) updates live.
 */
@Composable
fun rememberMaxRefreshRateHz(): Float? {
    val context = LocalContext.current
    val view = LocalView.current
    var maxHz by remember(context) {
        mutableStateOf(DisplayRefreshRateHelper.getMaxSupportedRefreshRateHz(context, view))
    }

    DisposableEffect(context, view) {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val refreshNow = {
            maxHz = DisplayRefreshRateHelper.getMaxSupportedRefreshRateHz(context, view)
            (context as? Activity)?.let { DisplayRefreshRateHelper.applyMaxRefreshRate(it) }
            DisplayRefreshRateHelper.applyViewHighRefreshRate(view, maxHz)
        }
        refreshNow()

        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = refreshNow()
            override fun onDisplayRemoved(displayId: Int) = refreshNow()
            override fun onDisplayChanged(displayId: Int) = refreshNow()
        }
        dm?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose {
            dm?.unregisterDisplayListener(listener)
        }
    }
    return maxHz
}

/**
 * Pins any Compose [Dialog] / [AlertDialog] window to the device's true max supported refresh rate.
 */
@Composable
fun LockDialogMaxRefreshRate() {
    val view = LocalView.current
    val context = LocalContext.current
    val providedMax = LocalMaxRefreshRateHz.current
    SideEffect {
        val window = DisplayRefreshRateHelper.findDialogWindow(view)
        val display = DisplayRefreshRateHelper.resolveDisplay(context, view)
        val targetHz = DisplayRefreshRateHelper.applyWindowMaxRefreshRate(window, display) ?: providedMax
        DisplayRefreshRateHelper.applyViewHighRefreshRate(view, targetHz)
    }
}

/**
 * Attaches frame-rate pinning & active scroll velocity reporting to a Compose [LazyListState]
 * using the device panel's exact max supported refresh rate (40, 60, 90, 120, 144, or any Hz).
 */
@Composable
fun Lock120HzScrollEffect(
    listState: LazyListState,
    targetHz: Float? = null
) {
    val view = LocalView.current
    val context = LocalContext.current
    val envMaxHz = LocalMaxRefreshRateHz.current
    val resolvedHz = DisplayRefreshRateHelper.resolveTargetFrameRateHz(targetHz)
        ?: envMaxHz
        ?: remember(context, view) { DisplayRefreshRateHelper.getMaxSupportedRefreshRateHz(context, view) }

    SideEffect {
        DisplayRefreshRateHelper.applyViewHighRefreshRate(view, resolvedHz)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && resolvedHz != null) {
        LaunchedEffect(listState, view, resolvedHz) {
            snapshotFlow { listState.isScrollInProgress }
                .distinctUntilChanged()
                .collect { scrolling ->
                    runCatching {
                        view.requestedFrameRate = resolvedHz
                        view.frameContentVelocity = if (scrolling) 2400f else 0f
                    }
                }
        }
    }
}

/**
 * Attaches frame-rate pinning & active scroll velocity reporting to standard [ScrollState] containers.
 */
@Composable
fun LockScrollableMaxRefreshRateEffect(
    scrollState: ScrollState,
    targetHz: Float? = null
) {
    val view = LocalView.current
    val context = LocalContext.current
    val envMaxHz = LocalMaxRefreshRateHz.current
    val resolvedHz = DisplayRefreshRateHelper.resolveTargetFrameRateHz(targetHz)
        ?: envMaxHz
        ?: remember(context, view) { DisplayRefreshRateHelper.getMaxSupportedRefreshRateHz(context, view) }

    SideEffect {
        DisplayRefreshRateHelper.applyViewHighRefreshRate(view, resolvedHz)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && resolvedHz != null) {
        LaunchedEffect(scrollState, view, resolvedHz) {
            snapshotFlow { scrollState.isScrollInProgress }
                .distinctUntilChanged()
                .collect { scrolling ->
                    runCatching {
                        view.requestedFrameRate = resolvedHz
                        view.frameContentVelocity = if (scrolling) 2400f else 0f
                    }
                }
        }
    }
}
