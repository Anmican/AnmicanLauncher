/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.libsdl.app

import org.anmican.launcher.utils.WindowSize
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewConfiguration
import java.util.concurrent.atomic.AtomicReference
import org.libsdl.app.anmican.GameLayerPresenter
import org.libsdl.app.anmican.HardwareMouse
import org.libsdl.app.anmican.MouseInputCoordinator
import org.libsdl.app.anmican.TouchMouse
import org.libsdl.app.anmican.TouchMouseConfig
import org.libsdl.app.anmican.ViewportTransform

/** Launcher extension; upstream SDL Java glue remains unchanged.
 * This package permits reading SDL's package-private relative mouse state. */
class AnmicanSurface @JvmOverloads constructor(
    context: Context,
    private var touchConfig: TouchMouseConfig = TouchMouseConfig(),
    private var renderScale: Float = 1f,
    awaitInitialInsets: Boolean = false,
) : SDLSurface(context) {
    private var acceptsGameInput = true

    internal fun setStartupInputBlocked(blocked: Boolean) {
        acceptsGameInput = !blocked
        SDLActivity.mHIDDeviceManager?.setFrozen(blocked)
        if (blocked && hasPointerCapture()) releasePointerCapture()
    }

    init {
        require(renderScale.isFinite() && renderScale > 0f)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            setSurfaceLifecycle(SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        }
        setOnGenericMotionListener { view, event ->
            !acceptsGameInput || handleHardwareMouse(event, captured = false) || SDLActivity.getMotionListener()
                .onGenericMotion(view, event)
        }
    }

    private data class PendingSurfaceChange(
        val holder: SurfaceHolder,
        val format: Int,
        val width: Int,
        val height: Int,
    )

    private var gameLayer: SurfaceControl? = null
    @Volatile
    private var renderSurface: Surface? = null
    private var renderSurfaceGeneration = 0L
    private var renderSurfaceAttached = false
    private var surfaceOffsetX = 0
    private var surfaceOffsetY = 0
    private var awaitingInitialInsets = awaitInitialInsets
    private var pendingSurfaceChange: PendingSurfaceChange? = null
    private var lastSurfaceChange: PendingSurfaceChange? = null
    private val initialInsetsFallback = Runnable { flushPendingSurfaceChange() }

    @Volatile
    private var lastAbsoluteCursorX: Float = Float.NaN
    @Volatile
    private var lastAbsoluteCursorY: Float = Float.NaN
    private val mouseCoordinator = MouseInputCoordinator { buttons, action, x, y, relative ->
        val viewport = currentViewport
        val mappedX = if (!relative && action != HardwareMouse.SCROLL && viewport != null) {
            viewport.viewToRenderX(x)
        } else {
            x
        }
        val mappedY = if (!relative && action != HardwareMouse.SCROLL && viewport != null) {
            viewport.viewToRenderY(y)
        } else {
            y
        }
        SDLActivity.onNativeMouse(buttons, action, mappedX, mappedY, relative)
        if (!relative && action != HardwareMouse.SCROLL) {
            val displayX = viewport?.renderToDisplayX(mappedX) ?: mappedX
            val displayY = viewport?.renderToDisplayY(mappedY) ?: mappedY
            lastAbsoluteCursorX = displayX
            lastAbsoluteCursorY = displayY
            onAbsoluteCursorChanged?.invoke(displayX, displayY)
        }
    }
    private val hardwareMouse = HardwareMouse { buttons, action, x, y, relative ->
        mouseCoordinator.emitFromSource(MouseInputCoordinator.Source.HARDWARE, buttons, action, x, y, relative)
    }
    private val density = resources.displayMetrics.density
    private val touchMouse = ViewConfiguration.get(context).let { config ->
        TouchMouse(
            slop = config.scaledTouchSlop.toFloat(),
            holdTimeout = touchConfig.holdTimeoutMs,
            scrollStep = HOTBAR_SCROLL_DP * density,
            // Normalize by density so the same physical swipe turns the same angle on any screen.
            lookScale = LOOK_COUNTS_PER_DP * touchConfig.lookSensitivity / density,
            flingMinVelocity = FLING_MIN_DP_PER_MS * density,
            flingMaxVelocity = maxOf(
                config.scaledMaximumFlingVelocity / 1000f,
                FLING_MIN_DP_PER_MS * density,
            ),
        ) { buttons, action, x, y, relative ->
            mouseCoordinator.emitFromSource(MouseInputCoordinator.Source.TOUCH, buttons, action, x, y, relative)
        }
    }
    private var menuGuiScale = 1

    init {
        updateMenuScrollStep()
    }
    private val touchTick = Runnable {
        val now = SystemClock.uptimeMillis()
        val relative = SDLActivity.getMotionListener().inRelativeMode()
        touchMouse.longPress(now, relative)
        touchMouse.fling(now, relative)
        scheduleTouchTick()
    }

    private fun scheduleTouchTick() {
        removeCallbacks(touchTick)
        val delay = when {
            touchMouse.isFlinging -> FRAME_MS
            // Also watch mouse-lock changes while a finger is held still.
            touchMouse.hasActiveGesture ->
                touchMouse.longPressDeadline?.let { it - SystemClock.uptimeMillis() } ?: 50L
            else -> return
        }
        postDelayed(touchTick, delay.coerceIn(1L, 50L))
    }

    private fun updateMenuScrollStep() {
        val scale = currentViewport?.displayScale ?: 1f
        touchMouse.menuScrollStep = (MENU_SCROLL_GUI_PX / touchConfig.menuScrollSpeed) * menuGuiScale * scale
    }

    /** Matches menu wheel notches to Minecraft list scrolling at the effective GUI scale. */
    fun setMenuGuiScale(scale: Int) {
        menuGuiScale = scale.coerceAtLeast(1)
        updateMenuScrollStep()
    }

    override fun onTouch(view: View, event: MotionEvent): Boolean {
        if (!acceptsGameInput) return true
        if (handleHardwareMouse(event, captured = false)) return true
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
            releaseTouch()
            return true
        }
        if (event.pointerCount == 0) return false
        val index = event.actionIndex
        val tool = event.getToolType(index)
        if (event.isFromSource(InputDevice.SOURCE_MOUSE) ||
            event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE) ||
            (tool != MotionEvent.TOOL_TYPE_FINGER && tool != MotionEvent.TOOL_TYPE_UNKNOWN)
        ) {
            return super.onTouch(view, event)
        }
        val relative = SDLActivity.getMotionListener().inRelativeMode()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            onTouchActivity?.invoke()
            hardwareMouse.release()
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        touchMouse.event(
            event.actionMasked, event.getPointerId(index),
            (0 until event.pointerCount).map {
                TouchMouse.Finger(
                    event.getPointerId(it),
                    event.getX(it),
                    event.getY(it)
                )
            },
            event.eventTime, relative
        )
        scheduleTouchTick()
        if (event.actionMasked == MotionEvent.ACTION_UP) parent?.requestDisallowInterceptTouchEvent(
            false
        )
        // Do not also send native touch: SDL touch-to-mouse emulation would duplicate clicks.
        return true
    }

    // SDL's generic listener handles hover/scroll, but drops captured MOVE and
    // BUTTON_PRESS/RELEASE. Captured x/y are deltas, never absolute positions.
    override fun onCapturedPointerEvent(event: MotionEvent): Boolean =
        !acceptsGameInput || handleHardwareMouse(event, captured = true)

    private fun handleHardwareMouse(event: MotionEvent, captured: Boolean): Boolean {
        if (event.pointerCount == 0) return false
        if (!captured && !event.isFromSource(InputDevice.SOURCE_MOUSE) &&
            !event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE) &&
            event.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE
        ) return false
        if (touchMouse.hasActiveGesture || touchMouse.isFlinging) releaseTouch()
        when (event.actionMasked) {
            MotionEvent.ACTION_SCROLL -> hardwareMouse.scroll(
                event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            )

            MotionEvent.ACTION_CANCEL -> hardwareMouse.release()
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP,
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE,
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                val listener = SDLActivity.getMotionListener()
                val relative = captured || listener.checkRelativeEvent(event)
                hardwareMouse.update(
                    event.buttonState,
                    if (captured) event.x else listener.getEventX(event, 0),
                    if (captured) event.y else listener.getEventY(event, 0), relative,
                    moving = event.actionMasked == MotionEvent.ACTION_MOVE ||
                            event.actionMasked == MotionEvent.ACTION_HOVER_MOVE
                )
            }

            else -> return false
        }
        if (event.actionMasked != MotionEvent.ACTION_CANCEL) {
            onHardwareMouseActivity?.invoke()
        }
        return true
    }

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        super.onPointerCaptureChange(hasCapture)
        if (!hasCapture) hardwareMouse.release()
    }

    fun updateTouchConfig(config: TouchMouseConfig) {
        touchConfig = config
        touchMouse.holdTimeout = config.holdTimeoutMs
        touchMouse.lookScale = LOOK_COUNTS_PER_DP * config.lookSensitivity / density
        updateMenuScrollStep()
    }

    fun moveOverlayCursor(x: Float, y: Float) {
        if (isInRelativeMouseMode) return
        if (touchMouse.hasActiveGesture || touchMouse.isFlinging) releaseTouch()
        val vp = currentViewport
        val surfaceX = vp?.displayToViewX(x) ?: x
        val surfaceY = vp?.displayToViewY(y) ?: y
        mouseCoordinator.moveOverlayCursor(surfaceX, surfaceY)
    }

    fun setOverlayMouseButton(buttonMask: Int, pressed: Boolean) {
        mouseCoordinator.setOverlayButton(buttonMask, pressed, isInRelativeMouseMode)
    }

    fun releaseOverlayMouse() {
        mouseCoordinator.releaseOverlay(isInRelativeMouseMode)
    }

    fun commitOverlayText(text: String) {
        SDLInputConnection.nativeCommitText(text, 1)
    }

    fun releaseTouch() {
        removeCallbacks(touchTick)
        touchMouse.cancel()
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun handlePause() {
        hardwareMouse.release()
        releaseOverlayMouse()
        releaseTouch()
        super.handlePause()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        if (!hasWindowFocus) {
            hardwareMouse.release()
            releaseOverlayMouse()
            releaseTouch()
        }
        super.onWindowFocusChanged(hasWindowFocus)
    }

    fun releaseGameLayer() {
        removeCallbacks(initialInsetsFallback)
        pendingSurfaceChange = null
        renderSurfaceAttached = false
        renderSurfaceGeneration++
        onFirstRenderSurfaceRequest = null
        lastSurfaceChange = null
        val layer = gameLayer ?: return
        renderSurface?.release()
        renderSurface = null
        layer.release()
        gameLayer = null
    }

    fun setRenderScale(nextScale: Float) {
        if (!nextScale.isFinite() || nextScale <= 0f) return
        if (nextScale == renderScale) return
        renderScale = nextScale
        val last = lastSurfaceChange ?: return
        if (!awaitingInitialInsets && last.holder.surface.isValid) {
            commitSurfaceChange(last.holder, last.format, last.width, last.height)
        }
    }

    fun setSurfaceOffset(offsetX: Int, offsetY: Int = 0) {
        if (surfaceOffsetX == offsetX && surfaceOffsetY == offsetY) return
        surfaceOffsetX = offsetX
        surfaceOffsetY = offsetY
        val current = currentViewport ?: return
        val updated = current.withSurfaceOffset(offsetX, offsetY)
        currentViewport = updated
        onViewportChanged?.invoke(updated)
    }

    fun markInitialInsetsReady(paddingChanged: Boolean) {
        if (!awaitingInitialInsets) return
        awaitingInitialInsets = false
        removeCallbacks(initialInsetsFallback)
        if (!paddingChanged) {
            flushPendingSurfaceChange()
            return
        }
        if (pendingSurfaceChange != null) {
            postDelayed(initialInsetsFallback, 200L)
        }
    }

    private fun flushPendingSurfaceChange() {
        awaitingInitialInsets = false
        val pending = pendingSurfaceChange ?: return
        pendingSurfaceChange = null
        if (pending.holder.surface.isValid) {
            commitSurfaceChange(pending.holder, pending.format, pending.width, pending.height)
        }
    }

    private val firstRenderSurfaceRequest = AtomicReference<((Long) -> Unit)?>(null)
    var onFirstRenderSurfaceRequest: ((Long) -> Unit)?
        get() = firstRenderSurfaceRequest.get()
        set(value) { firstRenderSurfaceRequest.set(value) }
    var onViewportChanged: ((ViewportTransform) -> Unit)? = null
    var onAbsoluteCursorChanged: ((surfaceX: Float, surfaceY: Float) -> Unit)? = null
    var onHardwareMouseActivity: (() -> Unit)? = null
    var onTouchActivity: (() -> Unit)? = null

    fun lastAbsoluteCursor(): Pair<Float, Float>? =
        if (lastAbsoluteCursorX.isFinite() && lastAbsoluteCursorY.isFinite()) {
            lastAbsoluteCursorX to lastAbsoluteCursorY
        } else {
            null
        }

    val isInRelativeMouseMode: Boolean
        get() = SDLActivity.getMotionListener().inRelativeMode()

    override fun getNativeSurface(): Surface = checkNotNull(renderSurface).also {
        firstRenderSurfaceRequest.getAndSet(null)?.let { callback ->
            val requestedAt = SystemClock.elapsedRealtime()
            post { callback(requestedAt) }
        }
    }

    internal data class RenderBuffer(val surface: Surface, val generation: Long)

    // Access from the Activity thread. This is the child producer given to Vulkan, not the holder.
    internal fun renderBuffer(): RenderBuffer? = renderSurface
        ?.takeIf { renderSurfaceAttached && it.isValid }
        ?.let { RenderBuffer(it, renderSurfaceGeneration) }

    override fun surfaceCreated(holder: SurfaceHolder) {
        renderSurfaceGeneration++
        Log.i("AnmicanLauncher/Surface", "created surface=${holder.surface}")
        val existing = gameLayer
        if (existing != null) {
            SurfaceControl.Transaction().use { tx ->
                tx.reparent(existing, surfaceControl)
                    .setLayer(existing, 1)
                    .setVisibility(existing, true)
                currentViewport?.let { GameLayerPresenter.configureLayer(tx, existing, it) }
                tx.apply()
            }
            renderSurfaceAttached = true
            return
        }
        val frame = holder.surfaceFrame
        val initialViewport = if (frame.width() > 0 && frame.height() > 0) {
            ViewportTransform.scaled(
                viewWidth = frame.width(),
                viewHeight = frame.height(),
                renderScale = renderScale,
                surfaceOffsetX = surfaceOffsetX,
                surfaceOffsetY = surfaceOffsetY,
            )
        } else {
            null
        }
        val layer = SurfaceControl.Builder().setName("Anmican game")
            .setBufferSize(
                initialViewport?.renderWidth ?: frame.width(),
                initialViewport?.renderHeight ?: frame.height(),
            ).setOpaque(true)
            .setParent(surfaceControl).build()
        gameLayer = layer
        renderSurface = Surface(layer)
        SurfaceControl.Transaction().use { tx ->
            tx.setLayer(layer, 1).setVisibility(layer, true)
            if (initialViewport != null) {
                GameLayerPresenter.configureLayer(tx, layer, initialViewport)
            }
            tx.apply()
        }
        renderSurfaceAttached = true
        super.surfaceCreated(holder)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        renderSurfaceAttached = false
        renderSurfaceGeneration++
        Log.i(
            "AnmicanLauncher/Surface",
            "destroyed attached=$isAttachedToWindow windowVisibility=$windowVisibility surface=${holder.surface}"
        )
        removeCallbacks(initialInsetsFallback)
        pendingSurfaceChange = null
        lastSurfaceChange = null
        hardwareMouse.release()
        releaseOverlayMouse()
        releaseTouch()
        gameLayer?.let { layer ->
            SurfaceControl.Transaction().use { it.reparent(layer, null).apply() }
        }
    }

    @Volatile
    private var currentViewport: ViewportTransform? = null

    // Publish before SDL can start its game thread in super.surfaceChanged().
    @Volatile
    internal lateinit var renderSize: WindowSize
        private set

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (awaitingInitialInsets) {
            pendingSurfaceChange = PendingSurfaceChange(holder, format, width, height)
            requestApplyInsets()
            removeCallbacks(initialInsetsFallback)
            postDelayed(initialInsetsFallback, 250L)
            return
        }
        pendingSurfaceChange = null
        removeCallbacks(initialInsetsFallback)
        commitSurfaceChange(holder, format, width, height)
    }

    private fun commitSurfaceChange(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        renderSurfaceGeneration++
        lastSurfaceChange = PendingSurfaceChange(holder, format, width, height)
        val vp = ViewportTransform.scaled(
            viewWidth = width,
            viewHeight = height,
            renderScale = renderScale,
            surfaceOffsetX = surfaceOffsetX,
            surfaceOffsetY = surfaceOffsetY,
        )
        Log.i(
            "AnmicanLauncher/Surface",
            "changed view=${vp.viewWidth}x${vp.viewHeight} render=${vp.renderWidth}x${vp.renderHeight} scale=${vp.displayScale} surface=${holder.surface}"
        )
        gameLayer?.let { layer ->
            SurfaceControl.Transaction().use { tx ->
                GameLayerPresenter.configureLayer(tx, layer, vp)
                tx.apply()
            }
        }
        currentViewport = vp
        renderSize = WindowSize(vp.renderWidth, vp.renderHeight)
        updateMenuScrollStep()
        onViewportChanged?.invoke(vp)
        super.surfaceChanged(holder, format, vp.renderWidth, vp.renderHeight)
        // Keep SDLSurface's View dimensions for fallback stylus touch normalization.
        mWidth = vp.viewWidth.toFloat()
        mHeight = vp.viewHeight.toFloat()
    }

    private companion object {
        /** Relative mouse counts per dp at sensitivity 1.0 (scaled up for responsive mobile turning). */
        const val LOOK_COUNTS_PER_DP = 4.5f
        const val HOTBAR_SCROLL_DP = 48f
        /** Minecraft lists scroll itemHeight / 2 per notch; 16 GUI px sits between 25 and 36 px rows. */
        const val MENU_SCROLL_GUI_PX = 16f
        const val FLING_MIN_DP_PER_MS = 0.3f
        const val FRAME_MS = 16L
    }
}
