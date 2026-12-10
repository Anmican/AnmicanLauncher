/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.math

import org.anmican.overlay.model.ButtonPosition
import org.anmican.overlay.model.ButtonSize
import org.anmican.overlay.model.JoystickData
import kotlin.math.roundToInt

data class WidgetBoundsPx(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

object LayoutPlacementMath {
    private const val POSITION_SCALE = 10000f
    private const val PERCENTAGE_SCALE = 10000f
    private const val MIN_JOYSTICK_DP = 20f

    fun resolveSizePx(
        size: ButtonSize,
        containerW: Int,
        containerH: Int,
        density: Float,
        wrapW: Int,
        wrapH: Int,
    ): Pair<Int, Int> {
        return when (size.type) {
            ButtonSize.Type.DP -> {
                val w = (size.widthDp.coerceAtLeast(1f) * density).roundToInt().coerceAtLeast(1)
                val h = (size.heightDp.coerceAtLeast(1f) * density).roundToInt().coerceAtLeast(1)
                w to h
            }
            ButtonSize.Type.PERCENTAGE -> {
                val refW = if (size.widthReference == ButtonSize.Reference.SCREEN_WIDTH) containerW else containerH
                val refH = if (size.heightReference == ButtonSize.Reference.SCREEN_WIDTH) containerW else containerH
                val w = (refW.coerceAtLeast(1) * (size.widthPercentage.coerceIn(100, 10000) / PERCENTAGE_SCALE))
                    .roundToInt().coerceAtLeast(1)
                val h = (refH.coerceAtLeast(1) * (size.heightPercentage.coerceIn(100, 10000) / PERCENTAGE_SCALE))
                    .roundToInt().coerceAtLeast(1)
                w to h
            }
            ButtonSize.Type.WRAP_CONTENT -> wrapW.coerceAtLeast(1) to wrapH.coerceAtLeast(1)
        }
    }

    fun resolveJoystickDiameterPx(
        data: JoystickData,
        containerH: Int,
        density: Float,
    ): Int {
        return when (data.sizeType) {
            ButtonSize.Type.PERCENTAGE -> {
                val ratio = data.sizePercentage.coerceIn(100, 10000) / PERCENTAGE_SCALE
                (containerH.coerceAtLeast(1) * ratio).roundToInt().coerceAtLeast(1)
            }
            ButtonSize.Type.DP, ButtonSize.Type.WRAP_CONTENT -> {
                (data.sizeDp.coerceAtLeast(MIN_JOYSTICK_DP) * density).roundToInt().coerceAtLeast(1)
            }
        }
    }

    fun resolvePositionPx(
        position: ButtonPosition,
        containerW: Int,
        containerH: Int,
        widgetW: Int,
        widgetH: Int,
    ): Pair<Int, Int> {
        val maxX = (containerW - widgetW).coerceAtLeast(0)
        val maxY = (containerH - widgetH).coerceAtLeast(0)
        val xRatio = position.x.coerceIn(0, 10000) / POSITION_SCALE
        val yRatio = position.y.coerceIn(0, 10000) / POSITION_SCALE
        return (maxX * xRatio).roundToInt() to (maxY * yRatio).roundToInt()
    }
}
