/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import org.anmican.launcher.utils.WindowSize
import java.util.concurrent.atomic.AtomicReference

/** Shared game layer and viewport. The backend owns the SurfaceView and forwards its callbacks. */
internal class GameRenderLayer(
    private val view: SurfaceView,
    awaitInitialInsets: Boolean,
    private val onLayerCreated: (SurfaceHolder) -> Unit,
    private val onBufferChanged: (SurfaceHolder, Int, ViewportTransform) -> Unit,
) : SurfaceHolder.Callback {
    private var renderScale = 1f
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

    fun releaseGameLayer() {
        view.removeCallbacks(initialInsetsFallback)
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
        view.removeCallbacks(initialInsetsFallback)
        if (!paddingChanged) {
            flushPendingSurfaceChange()
            return
        }
        if (pendingSurfaceChange != null) {
            view.postDelayed(initialInsetsFallback, 200L)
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
        set(value) {
            firstRenderSurfaceRequest.set(value)
        }
    var onViewportChanged: ((ViewportTransform) -> Unit)? = null

    fun requireSurface(): Surface = checkNotNull(renderSurface).also {
        firstRenderSurfaceRequest.getAndSet(null)?.let { callback ->
            val requestedAt = SystemClock.elapsedRealtime()
            view.post { callback(requestedAt) }
        }
    }

    internal data class RenderBuffer(val surface: Surface, val generation: Long)

    // Access from the Activity thread. This is the child producer given to the graphics backend, not the holder.
    internal fun renderBuffer(): RenderBuffer? = renderSurface
        ?.takeIf { renderSurfaceAttached && it.isValid }
        ?.let { RenderBuffer(it, renderSurfaceGeneration) }

    override fun surfaceCreated(holder: SurfaceHolder) {
        renderSurfaceGeneration++
        Log.i("AnmicanLauncher/Surface", "created surface=${holder.surface}")
        val existing = gameLayer
        if (existing != null) {
            SurfaceControl.Transaction().use { tx ->
                tx.reparent(existing, view.surfaceControl)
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
            .setParent(view.surfaceControl).build()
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
        onLayerCreated(holder)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        renderSurfaceAttached = false
        renderSurfaceGeneration++
        Log.i(
            "AnmicanLauncher/Surface",
            "destroyed attached=${view.isAttachedToWindow} windowVisibility=${view.windowVisibility} surface=${holder.surface}"
        )
        view.removeCallbacks(initialInsetsFallback)
        pendingSurfaceChange = null
        lastSurfaceChange = null
        gameLayer?.let { layer ->
            SurfaceControl.Transaction().use { it.reparent(layer, null).apply() }
        }
    }

    @Volatile
    var currentViewport: ViewportTransform? = null
        private set

    val attachedViewport get() = currentViewport.takeIf { renderSurfaceAttached }

    // Publish before the backend can start its game thread.
    @Volatile
    internal lateinit var renderSize: WindowSize
        private set

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (awaitingInitialInsets) {
            pendingSurfaceChange = PendingSurfaceChange(holder, format, width, height)
            view.requestApplyInsets()
            view.removeCallbacks(initialInsetsFallback)
            view.postDelayed(initialInsetsFallback, 250L)
            return
        }
        pendingSurfaceChange = null
        view.removeCallbacks(initialInsetsFallback)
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
        onViewportChanged?.invoke(vp)
        onBufferChanged(holder, format, vp)
    }
}
