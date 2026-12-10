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
            else -> return null
        }
        return context.getDrawable(resId)?.mutate()
    }
}

internal object OverlayStyle {
    const val BASE_FILL_COLOR: Int = 0x5C18181A
    const val JOYSTICK_FILL_COLOR: Int = 0x5218181A
    const val JOYSTICK_THUMB_FILL_COLOR: Int = 0x52EBEBEE
    const val HOTBAR_INV_FILL_COLOR: Int = 0x8A18181A.toInt()
    const val HINT_FILL_COLOR: Int = 0xC818181A.toInt()

    const val OUTER_BORDER_COLOR: Int = 0x57FFFFFF
    const val JOYSTICK_THUMB_BORDER_COLOR: Int = 0x85FFFFFF.toInt()
    const val INNER_HAIRLINE_COLOR: Int = 0x44000000

    const val ACTIVE_FILL_COLOR: Int = 0x47FFFFFF
    const val ACTIVE_BORDER_COLOR: Int = 0xE6FFFFFF.toInt()

    const val IME_ACCENT_FILL_COLOR: Int = 0x73246BCE
    const val IME_ACCENT_BORDER_COLOR: Int = 0xFF9DC6FF.toInt()
    const val IME_ACCENT_RING_COLOR: Int = 0x599DC6FF

    const val ICON_COLOR: Int = 0xE6FFFFFF.toInt()
    const val ICON_ACTIVE_COLOR: Int = 0xFFFFFFFF.toInt()
    const val CARDINAL_TICK_COLOR: Int = 0x70FFFFFF

    const val HOTBAR_FLASH_FILL_COLOR: Int = 0x38FFFFFF
    const val HOTBAR_FLASH_BORDER_COLOR: Int = 0xE8FFFFFF.toInt()

    const val BORDER_WIDTH_DP = 1.5f
    const val SQUARE_CORNER_DP = 4f
    const val INVENTORY_CORNER_DP = 2f
    const val PRESSED_SCALE = 0.94f
    const val FADE_HIDDEN_SCALE = 0.95f
    const val FADE_DURATION_MS = 180L

    fun dp(context: Context, value: Float): Float =
        value * context.resources.displayMetrics.density
}
