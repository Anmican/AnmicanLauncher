/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.math

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class JoystickDirection {
    EAST,
    NORTH_EAST,
    NORTH,
    NORTH_WEST,
    WEST,
    SOUTH_WEST,
    SOUTH,
    SOUTH_EAST,
    NONE,
}

data class JoystickSample(
    val normalizedX: Float,
    val normalizedY: Float,
    val thumbX: Float,
    val thumbY: Float,
    val sprintZoneVisible: Boolean,
    val sprinting: Boolean,
    val direction: JoystickDirection = JoystickDirection.NONE,
)

object JoystickMath {
    const val DEFAULT_FORWARD_CONE_HALF_ANGLE_RAD = 0.48f
    private const val SECTOR_SIZE_DEG = 45.0
    private const val HALF_SECTOR_DEG = 22.5

    fun evaluate(
        dx: Float,
        dy: Float,
        travelRadius: Float,
        sprintRevealRadius: Float,
        sprintEngageRadius: Float,
        sprintSnapOffsetY: Float,
        sprintEnabled: Boolean = true,
        forwardConeHalfAngleRad: Float = DEFAULT_FORWARD_CONE_HALF_ANGLE_RAD,
        deadZoneRadius: Float = 0f,
    ): JoystickSample {
        require(travelRadius > 0f) { "travelRadius must be positive" }
        val dist = hypot(dx, dy)
        if (dist <= 0f) {
            return JoystickSample(
                normalizedX = 0f,
                normalizedY = 0f,
                thumbX = 0f,
                thumbY = 0f,
                sprintZoneVisible = false,
                sprinting = false,
                direction = JoystickDirection.NONE,
            )
        }

        // Angle relative to straight-forward (-Y axis): 0 means straight up.
        val angleFromForward = abs(atan2(dx, -dy))
        val inForwardCone = sprintEnabled && angleFromForward <= forwardConeHalfAngleRad
        val sprintZoneVisible = inForwardCone && dist > sprintRevealRadius
        val sprinting = inForwardCone && dist >= sprintEngageRadius

        if (sprinting) {
            return JoystickSample(
                normalizedX = 0f,
                normalizedY = 1f,
                thumbX = 0f,
                thumbY = -sprintSnapOffsetY,
                sprintZoneVisible = true,
                sprinting = true,
                direction = JoystickDirection.NORTH,
            )
        }

        val clamped = minOf(dist, travelRadius)
        val angle = atan2(dy, dx)
        val thumbX = cos(angle) * clamped
        val thumbY = sin(angle) * clamped
        val direction = if (dist < deadZoneRadius.coerceAtLeast(0f)) {
            JoystickDirection.NONE
        } else {
            resolveDirection(dx, dy)
        }

        return JoystickSample(
            normalizedX = (thumbX / travelRadius).coerceIn(-1f, 1f),
            normalizedY = (-thumbY / travelRadius).coerceIn(-1f, 1f),
            thumbX = thumbX,
            thumbY = thumbY,
            sprintZoneVisible = sprintZoneVisible,
            sprinting = false,
            direction = direction,
        )
    }

    /**
     * Maps vector `(dx, dy)` in screen coordinates (+X right, +Y down) to 8 compass sectors.
     */
    fun resolveDirection(dx: Float, dy: Float): JoystickDirection {
        if (dx == 0f && dy == 0f) return JoystickDirection.NONE
        val deg = atan2(dy.toDouble(), dx.toDouble()) * (180.0 / PI)
        return when {
            deg >= -HALF_SECTOR_DEG && deg < HALF_SECTOR_DEG -> JoystickDirection.EAST
            deg >= HALF_SECTOR_DEG && deg < HALF_SECTOR_DEG + SECTOR_SIZE_DEG -> JoystickDirection.SOUTH_EAST
            deg >= HALF_SECTOR_DEG + SECTOR_SIZE_DEG && deg < HALF_SECTOR_DEG + SECTOR_SIZE_DEG * 2 -> JoystickDirection.SOUTH
            deg >= HALF_SECTOR_DEG + SECTOR_SIZE_DEG * 2 && deg < HALF_SECTOR_DEG + SECTOR_SIZE_DEG * 3 -> JoystickDirection.SOUTH_WEST
            deg >= -(HALF_SECTOR_DEG + SECTOR_SIZE_DEG * 3) && deg < -(HALF_SECTOR_DEG + SECTOR_SIZE_DEG * 2) -> JoystickDirection.NORTH_WEST
            deg >= -(HALF_SECTOR_DEG + SECTOR_SIZE_DEG * 2) && deg < -(HALF_SECTOR_DEG + SECTOR_SIZE_DEG) -> JoystickDirection.NORTH
            deg >= -(HALF_SECTOR_DEG + SECTOR_SIZE_DEG) && deg < -HALF_SECTOR_DEG -> JoystickDirection.NORTH_EAST
            else -> JoystickDirection.WEST
        }
    }
}
