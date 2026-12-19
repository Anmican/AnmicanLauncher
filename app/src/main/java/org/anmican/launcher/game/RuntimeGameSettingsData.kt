/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.anmican.launcher.utils.SidePadding

@Serializable
internal data class RuntimeGameSettingsData(
    val menuOnboardingDone: Boolean = false,
    val gameplayOnboardingDone: Boolean = false,
    val inventoryExitHintShown: Boolean = false,
    val backKeyMode: BackKeyMode = BackKeyMode.Auto,
    val touchHoldMs: Int = TouchInput.DEFAULT_HOLD_MS,
    val touchLookSensitivity: Float = TouchInput.DEFAULT_LOOK_SENSITIVITY,
    val touchMenuScrollSpeed: Float = TouchInput.DEFAULT_MENU_SCROLL_SPEED,
    val selectedControlLayoutId: String? = null,
    val displaySettingsMigrated: Boolean = false,
    @SerialName("displaySidePaddingPx")
    val sidePaddingPx: Int? = null,
    @SerialName("displayRenderScale")
    val renderScale: Float = DisplayTuning.DEFAULT_RENDER_SCALE,
    val settingsTriggerX: Float? = null,
    val settingsTriggerY: Float? = null,
    val controlOpacity: Float = ControlTuning.DEFAULT_OPACITY,
)

/** Control presentation bounds; stored values are clamped on use so old or hand-edited configs still load. */
object ControlTuning {
    const val DEFAULT_OPACITY = 1.0f
    val opacityRange = 0.0f..1.0f
}

/** Touch tuning bounds; stored values are clamped on use so old or hand-edited configs still load. */
object TouchInput {
    const val DEFAULT_HOLD_MS = 300
    const val HOLD_MS_STEP = 50
    val holdMsRange = 150..800

    const val DEFAULT_LOOK_SENSITIVITY = 1.0f
    const val LOOK_SENSITIVITY_STEP = 0.1f
    val lookSensitivityRange = 0.2f..3.0f

    const val DEFAULT_MENU_SCROLL_SPEED = 1.0f
    const val MENU_SCROLL_SPEED_STEP = 0.1f
    val menuScrollSpeedRange = 0.2f..3.0f
}

internal val RuntimeGameSettingsData.effectiveTouchHoldMs: Int
    get() = touchHoldMs.coerceIn(TouchInput.holdMsRange)

internal val RuntimeGameSettingsData.effectiveTouchLookSensitivity: Float
    get() = if (touchLookSensitivity.isFinite()) {
        touchLookSensitivity.coerceIn(TouchInput.lookSensitivityRange)
    } else {
        TouchInput.DEFAULT_LOOK_SENSITIVITY
    }

internal val RuntimeGameSettingsData.effectiveTouchMenuScrollSpeed: Float
    get() = if (touchMenuScrollSpeed.isFinite()) {
        touchMenuScrollSpeed.coerceIn(TouchInput.menuScrollSpeedRange)
    } else {
        TouchInput.DEFAULT_MENU_SCROLL_SPEED
    }

internal val RuntimeGameSettingsData.effectiveRenderScale: Float
    get() = if (renderScale.isFinite()) {
        renderScale.coerceIn(DisplayTuning.renderScaleRange)
    } else {
        DisplayTuning.DEFAULT_RENDER_SCALE
    }

internal val RuntimeGameSettingsData.sidePadding: SidePadding
    get() = sidePaddingPx?.let { SidePadding.Fixed(it.coerceAtLeast(0)) } ?: SidePadding.Auto

internal val RuntimeGameSettingsData.effectiveControlOpacity: Float
    get() = if (controlOpacity.isFinite()) {
        controlOpacity.coerceIn(ControlTuning.opacityRange)
    } else {
        ControlTuning.DEFAULT_OPACITY
    }

@Serializable
enum class BackKeyMode {
    Auto,
    Callback,
    Legacy,
}
