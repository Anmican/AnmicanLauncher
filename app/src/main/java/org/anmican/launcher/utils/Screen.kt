/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.utils

import android.os.Build
import android.view.RoundedCorner
import android.view.WindowInsets
import kotlin.math.ceil
import kotlin.math.sqrt

internal data class WindowSize(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0) { "Invalid window size: ${width}x$height" }
    }
}

internal data class EdgeInsetsPx(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
)

/** Horizontal safe area works with either landscape rotation, including hidden system bars. */
object ScreenEdges {
    private const val MINIMUM_GAME_ASPECT_RATIO = 4.0 / 3.0

    fun maxGameSidePaddingPx(windowWidth: Int, windowHeight: Int): Int {
        if (windowWidth <= 0 || windowHeight <= 0) return 0
        val minWidth = ceil(windowHeight * MINIMUM_GAME_ASPECT_RATIO).toInt()
        return ((windowWidth - minWidth) / 2).coerceAtLeast(0)
    }

    internal fun resolveGameSidePaddingPx(
        setting: SidePadding,
        insets: WindowInsets?,
        windowWidth: Int,
        windowHeight: Int,
        isInMultiWindowMode: Boolean,
    ): Int = resolveGameSidePaddingPx(
        setting = setting,
        autoInsetPx = recommendedHorizontalInsetPx(insets),
        windowWidth = windowWidth,
        windowHeight = windowHeight,
        isInMultiWindowMode = isInMultiWindowMode,
    )

    internal fun resolveGameSidePaddingPx(
        setting: SidePadding,
        autoInsetPx: Int,
        windowWidth: Int,
        windowHeight: Int,
        isInMultiWindowMode: Boolean,
    ): Int {
        if (isInMultiWindowMode || windowWidth <= 0 || windowHeight <= 0) return 0
        val raw = when (setting) {
            SidePadding.Auto -> autoInsetPx.coerceAtLeast(0)
            is SidePadding.Fixed -> setting.px.coerceAtLeast(0)
        }
        return raw.coerceIn(0, maxGameSidePaddingPx(windowWidth, windowHeight))
    }

    fun recommendedHorizontalInsetPx(insets: WindowInsets?): Int {
        if (insets == null) return 0
        var left = insets.displayCutout?.safeInsetLeft ?: 0
        var right = insets.displayCutout?.safeInsetRight ?: 0
        if (Build.VERSION.SDK_INT >= 31) {
            left = maxOf(
                left,
                insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0,
                insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0
            )
            right = maxOf(
                right,
                insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0,
                insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0
            )
        }
        return maxOf(left, right)
    }

    internal fun launcherPaddingPx(
        insets: WindowInsets?,
        baseHorizontalPx: Int,
        baseVerticalPx: Int,
    ): EdgeInsetsPx {
        val cutout = insets?.displayCutout
        val topLeftRadius = if (insets != null && Build.VERSION.SDK_INT >= 31) {
            insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
        } else 0
        val topRightRadius = if (insets != null && Build.VERSION.SDK_INT >= 31) {
            insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0
        } else 0
        val bottomLeftRadius = if (insets != null && Build.VERSION.SDK_INT >= 31) {
            insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0
        } else 0
        val bottomRightRadius = if (insets != null && Build.VERSION.SDK_INT >= 31) {
            insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0
        } else 0

        return launcherPaddingPx(
            cutoutLeftPx = cutout?.safeInsetLeft ?: 0,
            cutoutTopPx = cutout?.safeInsetTop ?: 0,
            cutoutRightPx = cutout?.safeInsetRight ?: 0,
            cutoutBottomPx = cutout?.safeInsetBottom ?: 0,
            topLeftRadiusPx = topLeftRadius,
            topRightRadiusPx = topRightRadius,
            bottomLeftRadiusPx = bottomLeftRadius,
            bottomRightRadiusPx = bottomRightRadius,
            baseHorizontalPx = baseHorizontalPx,
            baseVerticalPx = baseVerticalPx,
        )
    }

    internal fun launcherPaddingPx(
        cutoutLeftPx: Int = 0,
        cutoutTopPx: Int = 0,
        cutoutRightPx: Int = 0,
        cutoutBottomPx: Int = 0,
        topLeftRadiusPx: Int = 0,
        topRightRadiusPx: Int = 0,
        bottomLeftRadiusPx: Int = 0,
        bottomRightRadiusPx: Int = 0,
        baseHorizontalPx: Int,
        baseVerticalPx: Int,
    ): EdgeInsetsPx {
        val baseHorizontal = baseHorizontalPx.coerceAtLeast(0)
        val baseVertical = baseVerticalPx.coerceAtLeast(0)
        val top = cutoutTopPx.coerceAtLeast(0) + baseVertical
        val bottom = cutoutBottomPx.coerceAtLeast(0) + baseVertical
        val left = maxOf(
            cutoutLeftPx.coerceAtLeast(0) + baseHorizontal,
            cornerHorizontalInsetPx(topLeftRadiusPx.coerceAtLeast(0), top),
            cornerHorizontalInsetPx(bottomLeftRadiusPx.coerceAtLeast(0), bottom),
        )
        val right = maxOf(
            cutoutRightPx.coerceAtLeast(0) + baseHorizontal,
            cornerHorizontalInsetPx(topRightRadiusPx.coerceAtLeast(0), top),
            cornerHorizontalInsetPx(bottomRightRadiusPx.coerceAtLeast(0), bottom),
        )
        return EdgeInsetsPx(left = left, top = top, right = right, bottom = bottom)
    }

    private fun cornerHorizontalInsetPx(
        radiusPx: Int,
        edgeOffsetPx: Int,
    ): Int {
        if (radiusPx <= 0 || edgeOffsetPx >= radiusPx) return 0
        val r = radiusPx.toDouble()
        val dy = r - edgeOffsetPx.coerceAtLeast(0).toDouble()
        val dx = sqrt((r * r - dy * dy).coerceAtLeast(0.0))
        return ceil(r - dx).toInt()
    }
}

internal sealed interface SidePadding {
    data object Auto : SidePadding
    data class Fixed(val px: Int) : SidePadding
}

internal fun SidePadding.pixelsFor(insets: WindowInsets?): Int = when (this) {
    SidePadding.Auto -> ScreenEdges.recommendedHorizontalInsetPx(insets)
    is SidePadding.Fixed -> px
}
