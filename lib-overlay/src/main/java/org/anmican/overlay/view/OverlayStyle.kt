/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.content.Context
import android.graphics.drawable.Drawable
import org.anmican.overlay.R

fun interface OverlayIconProvider {
    fun resolve(context: Context, iconKey: String): Drawable?
}

/**
 * Built-in icon provider strictly for launcher-internal HUD chrome
 * (soft keyboard toggle, hotbar "..." button, and joystick sprint badge).
 * User-configurable button icons are resolved externally per control layout package.
 */
object BuiltInIconProvider : OverlayIconProvider {
    override fun resolve(context: Context, iconKey: String): Drawable? {
        val resId = when (iconKey) {
            "keyboard" -> R.drawable.ic_overlay_keyboard
            "inventory" -> R.drawable.ic_overlay_inventory
            "sprint" -> R.drawable.ic_overlay_sprint
            "launcher" -> R.drawable.ic_overlay_launcher
            else -> return null
        }
        return context.getDrawable(resId)?.mutate()
    }
}

internal object OverlayStyle {
    // Modal & Panel surfaces (dark frosted slate)
    const val SCRIM_COLOR: Int = 0x78090B10
    const val PANEL_BG_COLOR: Int = 0xEE14171E.toInt()
    const val PANEL_BORDER_COLOR: Int = 0x24FFFFFF
    const val SUBCARD_BG_COLOR: Int = 0x12FFFFFF
    const val SUBCARD_BORDER_COLOR: Int = 0x16FFFFFF

    // HUD control surfaces
    const val BASE_FILL_COLOR: Int = 0x6612151C
    const val JOYSTICK_FILL_COLOR: Int = 0x4D12151C
    const val JOYSTICK_THUMB_FILL_COLOR: Int = 0x66E8EDF5
    const val HOTBAR_INV_FILL_COLOR: Int = 0x7812151C
    const val FLOATING_MOUSE_BG_COLOR: Int = 0xD614171E.toInt()

    // Strokes & Hairlines
    const val OUTER_BORDER_COLOR: Int = 0x33FFFFFF
    const val JOYSTICK_THUMB_BORDER_COLOR: Int = 0x66FFFFFF
    const val INNER_HAIRLINE_COLOR: Int = 0x1AFFFFFF

    // Interactive / Active states
    const val ACTIVE_FILL_COLOR: Int = 0x42FFFFFF
    const val ACTIVE_BORDER_COLOR: Int = 0xCCFFFFFF.toInt()

    // Accents (Cobalt blue & Emerald)
    const val ACCENT_PRIMARY_COLOR: Int = 0xFF3B7BF6.toInt()
    const val ACCENT_SOFT_FILL_COLOR: Int = 0x2E4C8DFF
    const val ACCENT_BORDER_COLOR: Int = 0xFF8AB8FF.toInt()
    const val IME_ACCENT_FILL_COLOR: Int = 0x733B7BF6
    const val IME_ACCENT_BORDER_COLOR: Int = 0xFF8AB8FF.toInt()
    const val IME_ACCENT_RING_COLOR: Int = 0x4D8AB8FF
    const val SUCCESS_COLOR: Int = 0xFF34C77B.toInt()
    const val SUCCESS_SOFT_FILL_COLOR: Int = 0x2E34C77B

    // Typography & Icons
    const val TEXT_PRIMARY_COLOR: Int = 0xF5FFFFFF.toInt()
    const val TEXT_SECONDARY_COLOR: Int = 0xB8E2E8F0.toInt()
    const val TEXT_MUTED_COLOR: Int = 0x85CBD5E1.toInt()
    const val ICON_COLOR: Int = 0xF0FFFFFF.toInt()
    const val ICON_ACTIVE_COLOR: Int = 0xFFFFFFFF.toInt()
    const val CARDINAL_TICK_COLOR: Int = 0x4DFFFFFF

    // Hotbar flash
    const val HOTBAR_FLASH_FILL_COLOR: Int = 0x33FFFFFF
    const val HOTBAR_FLASH_BORDER_COLOR: Int = 0xCCFFFFFF.toInt()

    // Unified Radii & Metrics
    const val BORDER_WIDTH_DP = 1f
    const val RADIUS_PANEL_DP = 16f
    const val RADIUS_CONTROL_DP = 10f
    const val RADIUS_PILL_DP = 999f
    const val INVENTORY_CORNER_DP = 4f
    const val PRESSED_SCALE = 0.94f
    const val FADE_HIDDEN_SCALE = 0.95f
    const val FADE_DURATION_MS = 180L

    fun dp(context: Context, value: Float): Float =
        value * context.resources.displayMetrics.density
}
