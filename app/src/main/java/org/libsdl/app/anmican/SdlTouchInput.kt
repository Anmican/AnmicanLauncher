/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.libsdl.app.anmican

import android.graphics.Matrix
import android.view.MotionEvent
import android.view.View
import org.anmican.launcher.game.ViewportTransform

/** Owns the SDL finger stream and maps view coordinates into the rendered viewport. */
internal class SdlTouchInput(
    private val surface: View,
    private val viewport: () -> ViewportTransform?,
    private val dispatch: (MotionEvent) -> Unit,
) {
    // Keep the active Android gesture for a synthetic CANCEL when dispatch is interrupted.
    private var nativeTouchGesture: MotionEvent? = null

    fun cancel() {
        val gesture = nativeTouchGesture ?: return
        nativeTouchGesture = null
        try {
            gesture.action = MotionEvent.ACTION_CANCEL
            forwardNativeTouch(gesture)
        } finally {
            gesture.recycle()
            surface.parent?.requestDisallowInterceptTouchEvent(false)
        }
    }

    fun handle(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (event.pointerCount == 0) {
            if (action == MotionEvent.ACTION_CANCEL) cancel()
            return true
        }
        if (action == MotionEvent.ACTION_DOWN) {
            cancel()
            if (viewport() == null) return true
            surface.parent?.requestDisallowInterceptTouchEvent(true)
        } else if (nativeTouchGesture?.deviceId != event.deviceId) {
            return true
        }

        forwardNativeTouch(event)
        nativeTouchGesture?.recycle()
        nativeTouchGesture = when (action) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                surface.parent?.requestDisallowInterceptTouchEvent(false)
                null
            }
            else -> MotionEvent.obtainNoHistory(event)
        }
        return true
    }

    private fun forwardNativeTouch(event: MotionEvent) {
        val viewport = viewport()
        if (viewport == null ||
            (viewport.displayOffsetX == 0f && viewport.displayOffsetY == 0f) ||
            (0 until event.pointerCount).any {
                val tool = event.getToolType(it)
                tool != MotionEvent.TOOL_TYPE_FINGER && tool != MotionEvent.TOOL_TYPE_UNKNOWN
            }
        ) {
            dispatch(event)
            return
        }

        // Insets are already reflected in View-local coordinates. Correct only the
        // letterbox from render-buffer rounding and let SDL normalize as usual.
        val adjusted = MotionEvent.obtainNoHistory(event)
        try {
            val transform = Matrix().apply {
                setTranslate(-viewport.displayOffsetX, -viewport.displayOffsetY)
                postScale(
                    (surface.width - 1f).coerceAtLeast(1f) / (viewport.displayWidth - 1f).coerceAtLeast(1f),
                    (surface.height - 1f).coerceAtLeast(1f) / (viewport.displayHeight - 1f).coerceAtLeast(1f),
                )
            }
            adjusted.transform(transform)
            dispatch(adjusted)
        } finally {
            adjusted.recycle()
        }
    }
}
