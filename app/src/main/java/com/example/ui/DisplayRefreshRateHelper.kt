package com.example.ui

import android.app.Activity
import android.os.Build
import android.view.Display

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
     * Applies [preferredDisplayModeId] and [preferredRefreshRate] on the Activity window so the OS
     * compositor targets 120 Hz or the highest refresh rate supported by the hardware panel.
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

        runCatching {
            val lp = activity.window.attributes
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
                activity.window.attributes = lp
            }
        }
        return best.refreshRateHz
    }
}
