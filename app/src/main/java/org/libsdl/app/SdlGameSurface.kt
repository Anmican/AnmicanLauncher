/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.libsdl.app

import android.content.Context
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.View
import org.anmican.launcher.game.GameSurface
import org.anmican.launcher.game.GameRenderLayer
import org.anmican.launcher.game.GamePointerInput
import org.anmican.launcher.game.ViewportTransform
import org.libsdl.app.anmican.SdlTouchInput
import org.libsdl.app.anmican.TouchRouter

/** Launcher extension; upstream SDL Java glue remains unchanged.
 * This package permits reading SDL's package-private relative mouse state. */
internal class SdlGameSurface(
    context: Context,
    awaitInitialInsets: Boolean = false,
) : SDLSurface(context), GameSurface {
    override val view get() = this
    private val touchRouter = TouchRouter(::releaseTouch)
    private fun releaseTouch() = pointer.releaseTouch()

    override val touchPassthrough: (Boolean) -> Unit = { enabled ->
        touchRouter.setEnabled(enabled, isInRelativeMouseMode)
    }

    // Poll even when fingers are stationary so opening a screen releases native touches.
    override fun syncTouchMode(): Boolean = isInRelativeMouseMode.also(touchRouter::sync)

    private var acceptsGameInput = true

    override fun setStartupInputBlocked(blocked: Boolean) {
        acceptsGameInput = !blocked
        SDLActivity.mHIDDeviceManager?.setFrozen(blocked)
        if (blocked) {
            nativeTouch.cancel()
            if (hasPointerCapture()) releasePointerCapture()
        }
    }

    init {
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            setSurfaceLifecycle(SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        }
        setOnGenericMotionListener { view, event ->
            !acceptsGameInput || handleHardwareMouse(
                event,
                captured = false
            ) || SDLActivity.getMotionListener()
                .onGenericMotion(view, event)
        }
    }

    override val layer = GameRenderLayer(
        this, awaitInitialInsets,
        onLayerCreated = { super.surfaceCreated(it) },
        onBufferChanged = ::notifySdl,
    )

    private val nativeTouch = SdlTouchInput(
        surface = this,
        viewport = { layer.attachedViewport },
        dispatch = { super.onTouch(this, it) },
    )

    override val pointer = GamePointerInput(
        this,
        emit = { buttons, action, x, y, relative -> SDLActivity.onNativeMouse(buttons, action, x, y, relative) },
        cancelNativeTouch = nativeTouch::cancel,
    )

    override fun onTouch(view: View, event: MotionEvent): Boolean {
        if (!acceptsGameInput) return true
        if (handleHardwareMouse(event, captured = false)) return true
        // Read SDL here too so a gesture never follows stale HUD polling state.
        when (touchRouter.route(isInRelativeMouseMode, event.actionMasked == MotionEvent.ACTION_DOWN)) {
            TouchRouter.Route.IGNORE -> return true
            TouchRouter.Route.SDL -> return nativeTouch.handle(event)
            TouchRouter.Route.MOUSE -> Unit
        }
        return pointer.touch(event) || super.onTouch(view, event)
    }

    override fun onCapturedPointerEvent(event: MotionEvent): Boolean =
        !acceptsGameInput || pointer.handleHardwareMouse(event, captured = true)

    private fun handleHardwareMouse(event: MotionEvent, captured: Boolean): Boolean {
        if (event.pointerCount == 0) return pointer.handleHardwareMouse(event, captured)
        val listener = SDLActivity.getMotionListener()
        return pointer.handleHardwareMouse(
            event, captured, listener.checkRelativeEvent(event),
            listener.getEventX(event, 0), listener.getEventY(event, 0),
        )
    }

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        super.onPointerCaptureChange(hasCapture)
        if (!hasCapture) pointer.releaseHardware()
    }

    override fun handlePause() {
        pointer.release()
        super.handlePause()
    }

    override fun onDetachedFromWindow() {
        nativeTouch.cancel()
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        if (!hasWindowFocus) pointer.release()
        super.onWindowFocusChanged(hasWindowFocus)
    }

    override val isInRelativeMouseMode: Boolean
        get() = SDLActivity.getMotionListener().inRelativeMode()

    override fun getNativeSurface(): Surface = layer.requireSurface()

    override fun surfaceCreated(holder: SurfaceHolder) = layer.surfaceCreated(holder)

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
        layer.surfaceChanged(holder, format, width, height)

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        layer.surfaceDestroyed(holder)
        pointer.release()
    }

    private fun notifySdl(holder: SurfaceHolder, format: Int, vp: ViewportTransform) {
        pointer.updateMenuScrollStep(vp.displayScale)
        super.surfaceChanged(holder, format, vp.renderWidth, vp.renderHeight)
        // SDL reports the render size to the game, but normalizes touch in View coordinates.
        mWidth = vp.viewWidth.toFloat()
        mHeight = vp.viewHeight.toFloat()
    }
}
