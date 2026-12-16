package com.example.ui

import android.app.Activity
import android.os.Build
import android.view.Display
import android.view.View
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.flow.distinctUntilChanged

data class DisplayModeCandidate(
    val modeId: Int,
    val physicalWidth: Int,
    val physicalHeight: Int,
    val refreshRateHz: Float
)

object DisplayRefreshRateHelper {

    /**
     * Selects the highest supported refresh rate at the current panel resolution (120 Hz, 144 Hz,
     * 90 Hz, or the phone's maximum supported rate) without altering native screen resolution.
     */
    fun pickBestDisplayMode(
        currentWidth: Int,
        currentHeight: Int,
        modes: List<DisplayModeCandidate>
    ): DisplayModeCandidate? {
        if (modes.isEmpty()) return null
        val sameResModes = modes.filter {
            it.physicalWidth == currentWidth && it.physicalHeight == currentHeight
        }
        val pool = sameResModes.ifEmpty { modes }
        return pool.maxByOrNull { it.refreshRateHz }
    }

    /**
     * Strict 120 Hz+ display & compositor lock:
     * 1. Sets [preferredDisplayModeId] & [preferredRefreshRate] to max panel Hz (e.g. 120 Hz on S21 Ultra).
     * 2. On Android 15+ (API 35+), disables Adaptive Refresh Rate power-saving 60 Hz downclocking,
     *    enables touch boost, and locks DecorView [requestedFrameRate] to the high refresh target.
     */
    @Suppress("DEPRECATION")
    fun applyMaxRefreshRate(activity: Activity): Float? {
        val display: Display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display ?: activity.windowManager?.defaultDisplay
        } else {
            activity.windowManager?.defaultDisplay
        } ?: return null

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
        ) ?: return currentMode?.refreshRate

        val targetHz = maxOf(best.refreshRateHz, 120f)
        runCatching {
            val window = activity.window
            val lp = window.attributes
            var changed = false
            if (lp.preferredDisplayModeId != best.modeId) {
                lp.preferredDisplayModeId = best.modeId
                changed = true
            }
            if (lp.preferredRefreshRate != best.refreshRateHz) {
                lp.preferredRefreshRate = best.refreshRateHz
                changed = true
            }
            if (changed) {
                window.attributes = lp
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                window.isFrameRatePowerSavingsBalanced = false
                applyViewHighRefreshRate(window.decorView, targetHz)
            }
        }
        return best.refreshRateHz
    }

    fun applyViewHighRefreshRate(view: View, targetHz: Float = 120f) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            runCatching {
                val safeTarget = maxOf(targetHz, 120f)
                if (view.requestedFrameRate != safeTarget) {
                    view.requestedFrameRate = safeTarget
                }
            }
        }
    }
}

/**
 * Attaches strict 120 Hz frame-rate pinning & active scroll velocity reporting to a Compose [LazyListState]
 * so LTPO displays hold full 120 Hz throughout drag, fling, and idle transitions.
 */
@Composable
fun Lock120HzScrollEffect(
    listState: LazyListState,
    targetHz: Float = 120f
) {
    val view = LocalView.current
    SideEffect {
        DisplayRefreshRateHelper.applyViewHighRefreshRate(view, targetHz)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        LaunchedEffect(listState, view, targetHz) {
            snapshotFlow { listState.isScrollInProgress }
                .distinctUntilChanged()
                .collect { scrolling ->
                    runCatching {
                        view.requestedFrameRate = maxOf(targetHz, 120f)
                        if (scrolling) {
                            view.frameContentVelocity = 2400f
                        }
                    }
                }
        }
    }
}

